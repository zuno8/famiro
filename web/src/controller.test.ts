import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { encode } from './core/b64';
import { Channel } from './core/channel';
import { generateKeyPair, randomBytes, utf8 } from './core/crypto';
import type { Reply } from './core/wire';
import type { Paired } from './store';

const relay = vi.hoisted(() => ({
  signIn: vi.fn(),
  signOut: vi.fn(),
  refused: vi.fn(),
  send: vi.fn(),
  listen: vi.fn(),
}));
const api = vi.hoisted(() => ({
  pair: vi.fn(),
  offer: vi.fn(),
}));
const store = vi.hoisted(() => ({
  loadPaired: vi.fn(),
  savePaired: vi.fn(),
  nextSeq: vi.fn(),
  forget: vi.fn(),
  keepStorage: vi.fn(),
  offset: vi.fn(),
  lastReply: vi.fn(),
  saveReply: vi.fn(),
}));
vi.mock('./relay', () => relay);
vi.mock('./api', () => api);
vi.mock('./store', () => store);

const { Controller } = await import('./controller');

const hub = generateKeyPair();
const paired: Paired = { homeId: encode(randomBytes(16)), hubPublic: hub.publicKey, keys: generateKeyPair() };
const hubChannel = new Channel(paired.keys, paired.homeId, paired.hubPublic);
const sealed = (reply: Reply) => JSON.stringify(hubChannel.seal('h2c', utf8(JSON.stringify(reply))));

let seq = 0;
let answer: (seq: number) => Partial<Reply> | null;
let listeners: Set<(text: string) => void>;

const reply = (fields: Partial<Reply>, at: number): Reply => ({
  seq: at,
  result: 'ok',
  state: 'unknown',
  ts: 0,
  ...fields,
});

beforeEach(() => {
  seq = 100;
  listeners = new Set();
  answer = () => ({ state: 'locked', paid: true });
  store.loadPaired.mockResolvedValue(paired);
  store.nextSeq.mockImplementation(async () => ++seq);
  store.forget.mockResolvedValue(undefined);
  store.offset.mockResolvedValue(0);
  store.lastReply.mockResolvedValue(null);
  store.saveReply.mockResolvedValue(undefined);
  relay.signIn.mockResolvedValue(undefined);
  relay.signOut.mockResolvedValue(undefined);
  relay.refused.mockImplementation((error: unknown) => error === 'refused');
  relay.listen.mockImplementation(async (_id: string, onMessage: (text: string) => void) => {
    listeners.add(onMessage);
    return () => listeners.delete(onMessage);
  });
  relay.send.mockImplementation(async () => {
    const fields = answer(seq);
    if (fields) {
      const text = sealed(reply(fields, seq));
      queueMicrotask(() => {
        for (const deliver of listeners) deliver(text);
      });
    }
    return true;
  });
});

afterEach(() => {
  vi.clearAllMocks();
  vi.useRealTimers();
});

const settle = () => new Promise((done) => setTimeout(done, 0));

async function started() {
  const controller = new Controller();
  await controller.start();
  await settle();
  return controller;
}

describe('Controller', () => {
  it('shows the pair screen when nothing is stored', async () => {
    store.loadPaired.mockResolvedValue(null);
    const controller = await started();
    expect(controller.current).toMatchObject({ loading: false, paired: false });
    expect(relay.send).not.toHaveBeenCalled();
  });

  it('asks for the status on start and shows the reply', async () => {
    answer = () => ({ state: 'locked', paid: true, update: '1.3.0' });
    const controller = await started();
    expect(controller.current).toMatchObject({
      paired: true,
      door: 'locked',
      paid: true,
      update: '1.3.0',
      problem: null,
    });
    expect(controller.current.updatedAt).not.toBeNull();
    expect(controller.current.busy).toBe(false);
  });

  it('keeps the shown state when the hub refuses because it is not paid', async () => {
    const controller = await started();
    answer = () => ({ result: 'error', error: 'not_paid', state: 'unknown', paid: false });
    controller.toggle();
    await settle();
    expect(controller.current).toMatchObject({ door: 'locked', paid: false, problem: null, busy: false });
  });

  it('shows a network problem when the relay fails', async () => {
    const controller = await started();
    relay.send.mockRejectedValueOnce(new Error('offline'));
    controller.refresh();
    await settle();
    expect(controller.current).toMatchObject({ door: 'unknown', problem: 'network', busy: false });
  });

  it('maps hub errors to problems', async () => {
    const controller = await started();
    for (const [error, problem] of [
      ['not_synced', 'not_synced'],
      ['not_confirmed', 'not_confirmed'],
      ['busy', 'busy'],
      ['app_unavailable', 'app'],
    ]) {
      answer = () => ({ result: 'error', error, state: 'unknown', paid: true });
      controller.refresh();
      await settle();
      expect(controller.current).toMatchObject({ door: 'unknown', problem });
    }
  });

  it('forgets the pairing when the hub removed this phone', async () => {
    const controller = await started();
    answer = () => ({ result: 'error', error: 'revoked', state: 'unknown' });
    controller.refresh();
    await settle();
    expect(store.forget).toHaveBeenCalled();
    expect(controller.current).toMatchObject({ paired: false, problem: 'revoked' });
  });

  it('sends unlock when locked and lock when unlocked', async () => {
    const controller = await started();
    answer = () => ({ state: 'unlocked', paid: true });
    controller.toggle();
    await settle();
    expect(controller.current.door).toBe('unlocked');
    answer = () => ({ state: 'locked', paid: true });
    controller.toggle();
    await settle();
    expect(controller.current.door).toBe('locked');
    expect(relay.send).toHaveBeenCalledTimes(3);
  });

  it('keeps one reply listener for all commands', async () => {
    const controller = await started();
    controller.refresh();
    await settle();
    controller.refresh();
    await settle();
    expect(relay.listen).toHaveBeenCalledTimes(1);
    controller.pause();
    await settle();
    expect(listeners.size).toBe(0);
  });

  it('sends nothing while the state is unknown', async () => {
    vi.useFakeTimers();
    answer = () => null;
    const controller = new Controller();
    await controller.start();
    await vi.advanceTimersByTimeAsync(15_000);
    relay.send.mockClear();
    controller.toggle();
    await vi.advanceTimersByTimeAsync(0);
    expect(relay.send).not.toHaveBeenCalled();
  });

  it('keeps the last reply time and hub version when the hub goes silent', async () => {
    answer = () => ({ state: 'locked', paid: true, hub: '0.1.1' });
    const controller = await started();
    const { lastReply } = controller.current;
    expect(lastReply).not.toBeNull();
    vi.useFakeTimers();
    answer = () => null;
    controller.refresh();
    await vi.advanceTimersByTimeAsync(15_000);
    expect(controller.current).toMatchObject({ problem: 'offline', lastReply, hub: '0.1.1' });
  });

  it('waits 15 seconds for a reply, then shows offline', async () => {
    const controller = await started();
    vi.useFakeTimers();
    answer = () => null;
    controller.refresh();
    await vi.advanceTimersByTimeAsync(14_999);
    expect(controller.current.busy).toBe(true);
    await vi.advanceTimersByTimeAsync(1);
    expect(controller.current).toMatchObject({
      door: 'unknown',
      problem: 'offline',
      updatedAt: null,
      paid: true,
      busy: false,
    });
  });

  it('stamps commands in hub time and sends once more after stale', async () => {
    const controller = await started();
    const stamps: number[] = [];
    relay.send.mockImplementation(async (_id: string, _text: string, now: number) => {
      stamps.push(now);
      const fields =
        stamps.length === 1 ? { result: 'error', error: 'stale', ts: now + 60_000 } : { state: 'unlocked' };
      const text = sealed(reply({ paid: true, ...fields } as Partial<Reply>, seq));
      queueMicrotask(() => {
        for (const deliver of listeners) deliver(text);
      });
      return true;
    });
    controller.refresh();
    await settle();
    const [first = 0, second = 0] = stamps;
    expect(stamps).toHaveLength(2);
    expect(second - first).toBeGreaterThanOrEqual(59_000);
    expect(store.saveReply).toHaveBeenCalled();
    expect(controller.current).toMatchObject({ door: 'unlocked', problem: null });
  });

  it('holds lock and unlock for the hub retry', async () => {
    const controller = await started();
    vi.useFakeTimers();
    answer = () => ({ result: 'error', error: 'not_synced', state: 'unknown', paid: true, retry: 30 });
    controller.refresh();
    await vi.advanceTimersByTimeAsync(0);
    expect(controller.current).toMatchObject({ held: true, problem: 'not_synced' });
    relay.send.mockClear();
    controller.resume();
    await vi.advanceTimersByTimeAsync(0);
    expect(relay.send).not.toHaveBeenCalled();
    await vi.advanceTimersByTimeAsync(30_000);
    expect(controller.current.held).toBe(false);
  });

  it('stops automatic status after no reply but allows a manual try', async () => {
    const controller = await started();
    vi.useFakeTimers();
    answer = () => null;
    controller.refresh();
    await vi.advanceTimersByTimeAsync(15_000);
    relay.send.mockClear();
    controller.resume();
    await vi.advanceTimersByTimeAsync(0);
    expect(relay.send).not.toHaveBeenCalled();
    controller.refresh();
    await vi.advanceTimersByTimeAsync(0);
    expect(relay.send).toHaveBeenCalledTimes(1);
  });

  it('shows the free end date from the reply', async () => {
    answer = () => ({ state: 'locked', paid: true, until: '2027-06-30' });
    const controller = await started();
    expect(controller.current).toMatchObject({ paid: true, until: '2027-06-30' });
  });

  it('rejects a malformed hub code without asking the relay', async () => {
    store.loadPaired.mockResolvedValue(null);
    const controller = await started();
    await controller.pairWithCode('?', 'turnstile');
    expect(controller.current.problem).toBe('bad_code');
    expect(api.offer).not.toHaveBeenCalled();
  });

  it('forgets the pairing when the relay refuses this phone', async () => {
    const controller = await started();
    relay.send.mockRejectedValueOnce('refused');
    controller.refresh();
    await settle();
    expect(store.forget).toHaveBeenCalled();
    expect(relay.signOut).toHaveBeenCalled();
    expect(controller.current).toMatchObject({ paired: false, problem: 'revoked' });
  });

  it('pairs with the pass from the QR and signs in with the token', async () => {
    store.loadPaired.mockResolvedValue(null);
    const controller = await started();
    api.pair.mockResolvedValue({ ok: true, body: { token: 'relay-token' } });
    relay.listen.mockImplementation(async (_id: string, onMessage: (text: string) => void) => {
      const ack = JSON.stringify(
        new Channel(paired.keys, paired.homeId, paired.hubPublic).seal(
          'h2c',
          utf8(JSON.stringify({ seq: 0, result: 'ok', state: 'unknown', ts: 0 }))
        )
      );
      queueMicrotask(() => onMessage(ack));
      return () => undefined;
    });
    controller.pairWithLink(
      `famiro://pair?h=${paired.homeId}&k=${encode(hub.publicKey)}&s=${encode(randomBytes(16))}&p=the-pass`
    );
    await settle();
    await settle();
    expect(api.pair).toHaveBeenCalledWith('the-pass', paired.homeId, expect.any(String), expect.any(String));
    expect(relay.signIn).toHaveBeenCalledWith('relay-token');
  });
});
