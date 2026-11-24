import { generateKeyPair } from './core/crypto';
import {
  codeMailboxId,
  normalizeCode,
  openCodeOffer,
  type PairingOffer,
  pairingRequest,
  parseOffer,
} from './core/pairing';
import { ClientSession } from './core/session';
import { type DoorState, ErrorCode, Mailbox, type Op, type Reply } from './core/wire';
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
  update: string | null;
}

const REPLY_TIMEOUT_MS = 90_000;
const PAIR_TIMEOUT_MS = 5 * 60_000;
const PICKUP_MS = 10_000;

const initial: State = {
  loading: true,
  paired: false,
  door: 'unknown',
  busy: false,
  problem: null,
  updatedAt: null,
  paid: false,
  update: null,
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

  get current(): State {
    return this.state;
  }

  subscribe(listener: (state: State) => void): () => void {
    this.listeners.add(listener);
    return () => this.listeners.delete(listener);
  }

  async start(): Promise<void> {
    this.paired = await store.loadPaired();
    this.set({ loading: false, paired: this.paired !== null });
    if (this.paired) this.refresh();
  }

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

  pairWithCode = async (input: string) => {
    if (this.state.busy) return;
    const code = normalizeCode(input);
    if (!code) return this.set({ problem: 'bad_code' });
    this.set({ busy: true, problem: null });
    let offer: PairingOffer | null;
    try {
      const sealed = await relay.read(codeMailboxId(code));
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
      await relay.put(Mailbox.pairing(offer.homeId), pairingRequest(offer, keys, await deviceName(), platform()));
      ack = await relay.awaitMessage(session.replyId, PAIR_TIMEOUT_MS, (text) => session.reply(text, 0));
    } catch {
      return this.set({ busy: false, problem: 'network' });
    }
    if (ack?.result !== 'ok') return this.set({ busy: false, problem: 'pair_failed' });
    this.paired = { homeId: offer.homeId, hubPublic: offer.hubPublic, keys };
    await store.savePaired(this.paired);
    await store.keepStorage();
    this.state = { ...initial, loading: false, paired: true };
    this.emit();
    this.refresh();
  }

  private async run(op: Op) {
    const paired = this.paired;
    if (!paired || this.state.busy) return;
    this.set({ busy: true, problem: null });
    let reply: Reply | null;
    try {
      reply = await this.send(paired, op);
    } catch {
      return this.set({ ...this.applied(null), problem: 'network' });
    }
    if (reply?.error === ErrorCode.revoked) return this.forget();
    this.set(this.applied(reply));
  }

  private async send(paired: store.Paired, op: Op): Promise<Reply | null> {
    const session = this.session(paired);
    const seq = await store.nextSeq();
    const command = session.command(op, seq, Date.now());
    await relay.put(session.commandId, command);
    const unclaimed = new Promise<void>((done) => setTimeout(done, PICKUP_MS)).then(() =>
      relay.withdraw(session.commandId, command)
    );
    return relay.awaitMessage(session.replyId, REPLY_TIMEOUT_MS, (text) => session.reply(text, seq), unclaimed);
  }

  private applied(reply: Reply | null): Partial<State> {
    const refused = reply?.error === ErrorCode.notPaid;
    const base: Partial<State> = {
      busy: false,
      problem: reply === null ? 'offline' : reply.error && !refused ? problemOf(reply.error) : null,
      paid: reply?.paid ?? this.state.paid,
      update: reply ? (reply.update ?? null) : this.state.update,
    };
    if (refused) return base;
    const door = reply?.state ?? 'unknown';
    return { ...base, door, updatedAt: door === 'unknown' ? null : Date.now() };
  }

  private async forget() {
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
