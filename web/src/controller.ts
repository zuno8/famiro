import * as api from './api';
import { generateKeyPair } from './core/crypto';
import { codeId, normalizeCode, openCodeOffer, type PairingOffer, pairingRequest, parseOffer } from './core/pairing';
import { ClientSession } from './core/session';
import { Backoff, HubClock } from './core/time';
import { type DoorState, ErrorCode, type Op, type Reply } from './core/wire';
import { deviceName, platform } from './device';
import * as relay from './relay';
import * as store from './store';

export type Problem =
  | 'code_not_found'
  | 'revoked'
  | 'offline'
  | 'not_synced'
  | 'app'
  | 'not_confirmed'
  | 'busy'
  | 'bad_code'
  | 'pair_failed'
  | 'network';

export interface State {
  loading: boolean;
  paired: boolean;
  door: DoorState;
  busy: boolean;
  problem: Problem | null;
  updatedAt: number | null;
  paid: boolean;
  until: string | null;
  update: string | null;
  held: boolean;
  hub: string | null;
  lastReply: number | null;
}

const REPLY_TIMEOUT_MS = 15_000;
const PAIR_TIMEOUT_MS = 5 * 60_000;

const initial: State = {
  loading: true,
  paired: false,
  door: 'unknown',
  busy: false,
  problem: null,
  updatedAt: null,
  paid: false,
  until: null,
  update: null,
  held: false,
  hub: null,
  lastReply: null,
};

const problemOf = (code: string): Problem => {
  switch (code) {
    case ErrorCode.notSynced:
      return 'not_synced';
    case ErrorCode.notConfirmed:
      return 'not_confirmed';
    case ErrorCode.busy:
      return 'busy';
    default:
      return 'app';
  }
};

export class Controller {
  private state: State = initial;
  private readonly listeners = new Set<(state: State) => void>();
  private paired: store.Paired | null = null;
  private readonly clock = new HubClock();
  private readonly silence = new Backoff(Date.now);
  private readonly waiting = new Set<(text: string) => void>();
  private unlisten: Promise<() => void> | null = null;
  private hold: ReturnType<typeof setTimeout> | null = null;

  get current(): State {
    return this.state;
  }

  subscribe(listener: (state: State) => void): () => void {
    this.listeners.add(listener);
    return () => this.listeners.delete(listener);
  }

  async start(): Promise<void> {
    this.paired = await store.loadPaired();
    this.clock.offsetMs = await store.offset();
    this.set({ loading: false, paired: this.paired !== null, lastReply: await store.lastReply() });
    if (this.paired) this.resume();
  }

  resume = () => {
    this.listen();
    if (this.silence.remainingMs() > 0 || this.state.held) return;
    this.refresh();
  };

  pause = () => {
    const unlisten = this.unlisten;
    this.unlisten = null;
    unlisten?.then((stop) => stop()).catch(() => undefined);
  };

  refresh = () => this.run('status');

  toggle = () => {
    if (this.state.door === 'locked') this.run('unlock');
    if (this.state.door === 'unlocked') this.run('lock');
  };

  pairWithLink = (uri: string) => {
    if (this.state.busy) return;
    const offer = parseOffer(uri);
    if (!offer) return this.set({ problem: 'bad_code' });
    this.pair(offer);
  };

  pairWithCode = async (input: string, turnstile: string) => {
    if (this.state.busy) return;
    const code = normalizeCode(input);
    if (!code) return this.set({ problem: 'bad_code' });
    this.set({ busy: true, problem: null });
    let offer: PairingOffer | null;
    try {
      const answer = await api.offer(codeId(code), turnstile);
      const sealed = typeof answer.body.sealed === 'string' ? answer.body.sealed : null;
      offer = sealed ? openCodeOffer(sealed, code) : null;
    } catch {
      return this.set({ busy: false, problem: 'network' });
    }
    this.set({ busy: false });
    if (!offer) return this.set({ problem: 'code_not_found' });
    this.pair(offer);
  };

  private async pair(offer: PairingOffer) {
    const keys = generateKeyPair();
    const session = new ClientSession(keys, offer.homeId, offer.hubPublic);
    this.set({ busy: true, problem: null });
    let ack: Reply | null;
    try {
      const request = pairingRequest(offer, keys, await deviceName(), platform());
      const answer = await api.pair(offer.pass, offer.homeId, request, platform());
      if (typeof answer.body.token !== 'string') return this.set({ busy: false, problem: 'code_not_found' });
      this.pause();
      await relay.signIn(answer.body.token);
      ack = await this.firstReply(session.replyId, PAIR_TIMEOUT_MS, (text) => session.reply(text, 0));
    } catch {
      return this.set({ busy: false, problem: 'network' });
    }
    if (ack?.result !== 'ok') return this.set({ busy: false, problem: 'pair_failed' });
    this.paired = { homeId: offer.homeId, hubPublic: offer.hubPublic, keys };
    await store.savePaired(this.paired);
    await this.learn(ack);
    await store.keepStorage();
    this.state = { ...initial, loading: false, paired: true };
    this.emit();
    this.resume();
  }

  private firstReply(id: string, timeoutMs: number, accept: (text: string) => Reply | null): Promise<Reply | null> {
    return new Promise((resolve, reject) => {
      let done = false;
      const stopping = relay.listen(
        id,
        (text) => {
          const reply = accept(text);
          if (reply) finish(reply);
        },
        reject
      );
      const timer = setTimeout(() => finish(null), timeoutMs);
      const finish = (reply: Reply | null) => {
        if (done) return;
        done = true;
        clearTimeout(timer);
        stopping.then((stop) => stop()).catch(() => undefined);
        resolve(reply);
      };
      stopping.catch(reject);
    });
  }

  private listen() {
    const paired = this.paired;
    if (!paired || this.unlisten) return;
    const unlisten = relay.listen(
      this.session(paired).replyId,
      (text) => {
        for (const deliver of this.waiting) deliver(text);
      },
      (error) => {
        if (this.unlisten === unlisten) this.unlisten = null;
        if (relay.refused(error)) this.forget();
      }
    );
    this.unlisten = unlisten;
    unlisten.catch(() => {
      if (this.unlisten === unlisten) this.unlisten = null;
    });
  }

  private async run(op: Op) {
    const paired = this.paired;
    if (!paired || this.state.busy) return;
    this.set({ busy: true, problem: null });
    this.listen();
    let reply: Reply | null;
    try {
      reply = await this.send(paired, op);
    } catch (error) {
      if (relay.refused(error)) return this.forget();
      this.silence.fail();
      return this.set({ ...this.applied(null), problem: 'network' });
    }
    if (reply?.error === ErrorCode.revoked) return this.forget();
    if (reply) this.silence.reset();
    else this.silence.fail();
    this.holdFor(reply?.retry);
    this.set(this.applied(reply));
  }

  private holdFor(seconds: number | undefined) {
    if (this.hold) clearTimeout(this.hold);
    this.hold = null;
    if (!seconds) return this.set({ held: false });
    this.set({ held: true });
    this.hold = setTimeout(() => this.set({ held: false }), seconds * 1000);
  }

  private async send(paired: store.Paired, op: Op): Promise<Reply | null> {
    const first = await this.exchange(paired, op);
    if (first?.error !== ErrorCode.stale) return first;
    return this.exchange(paired, op);
  }

  private async exchange(paired: store.Paired, op: Op): Promise<Reply | null> {
    const session = this.session(paired);
    const seq = await store.nextSeq();
    let deliver: (text: string) => void = () => undefined;
    let timer: ReturnType<typeof setTimeout> | undefined;
    const reply = new Promise<Reply | null>((resolve) => {
      deliver = (text) => {
        const answer = session.reply(text, seq);
        if (answer) resolve(answer);
      };
      timer = setTimeout(() => resolve(null), REPLY_TIMEOUT_MS);
    });
    this.waiting.add(deliver);
    try {
      const now = this.clock.now(Date.now());
      const sent = await relay.send(session.commandId, session.command(op, seq, now), now);
      if (!sent) return null;
      const answer = await reply;
      if (answer) await this.learn(answer);
      return answer;
    } finally {
      this.waiting.delete(deliver);
      clearTimeout(timer);
    }
  }

  private async learn(reply: Reply) {
    const now = Date.now();
    this.clock.learn(reply, now);
    await store.saveReply(this.clock.offsetMs, now);
  }

  private applied(reply: Reply | null): Partial<State> {
    const refused = reply?.error === ErrorCode.notPaid;
    const base: Partial<State> = {
      busy: false,
      problem: reply === null ? 'offline' : reply.error && !refused ? problemOf(reply.error) : null,
      paid: reply?.paid ?? this.state.paid,
      until: reply ? (reply.until ?? null) : this.state.until,
      update: reply ? (reply.update ?? null) : this.state.update,
      hub: reply?.hub ?? this.state.hub,
      lastReply: reply ? Date.now() : this.state.lastReply,
    };
    if (refused) return base;
    const door = reply?.state ?? 'unknown';
    return { ...base, door, updatedAt: door === 'unknown' ? null : Date.now() };
  }

  private async forget() {
    this.pause();
    await relay.signOut().catch(() => undefined);
    await store.forget();
    this.paired = null;
    this.state = { ...initial, loading: false, problem: 'revoked' };
    this.emit();
  }

  private session(paired: store.Paired): ClientSession {
    return new ClientSession(paired.keys, paired.homeId, paired.hubPublic);
  }

  private set(patch: Partial<State>) {
    this.state = { ...this.state, ...patch };
    this.emit();
  }

  private emit() {
    for (const listener of this.listeners) listener(this.state);
  }
}
