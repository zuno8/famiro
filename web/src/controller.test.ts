import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { encode } from './core/b64';
import { Channel } from './core/channel';
import { generateKeyPair, randomBytes, utf8 } from './core/crypto';
import type { Reply } from './core/wire';
import type { Paired } from './store';

const relay = vi.hoisted(() => ({
  put: vi.fn(),
  read: vi.fn(),
  awaitMessage: vi.fn(),
  withdraw: vi.fn(),
}));
const store = vi.hoisted(() => ({
  loadPaired: vi.fn(),
  savePaired: vi.fn(),
  nextSeq: vi.fn(),
  forget: vi.fn(),
  keepStorage: vi.fn(),
}));
vi.mock('./relay', () => relay);
vi.mock('./store', () => store);

const { Controller } = await import('./controller');

const hub = generateKeyPair();
const paired: Paired = { homeId: encode(randomBytes(16)), hubPublic: hub.publicKey, keys: generateKeyPair() };
const hubChannel = new Channel(paired.keys, paired.homeId, paired.hubPublic);
const sealed = (reply: Reply) => JSON.stringify(hubChannel.seal('h2c', utf8(JSON.stringify(reply))));

let seq = 0;
let answer: (seq: number) => Partial<Reply> | null;

const reply = (fields: Partial<Reply>, at: number): Reply => ({
  seq: at,
  result: 'ok',
  state: 'unknown',
  ts: 0,
  ...fields,
});

beforeEach(() => {
  seq = 100;
  answer = () => ({ state: 'locked', paid: true });
  store.loadPaired.mockResolvedValue(paired);
  store.nextSeq.mockImplementation(async () => ++seq);
  store.forget.mockResolvedValue(undefined);
  relay.put.mockResolvedValue(undefined);
  relay.withdraw.mockResolvedValue(false);
  relay.awaitMessage.mockImplementation(
    async (_id: string, _timeout: number, accept: (text: string) => Reply | null) => {
      const fields = answer(seq);
      return fields ? accept(sealed(reply(fields, seq))) : null;
    }
  );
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
    expect(relay.put).not.toHaveBeenCalled();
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

  it('shows offline and an unknown state when no reply comes', async () => {
    const controller = await started();
    answer = () => null;
    controller.refresh();
    await settle();
    expect(controller.current).toMatchObject({ door: 'unknown', problem: 'offline', updatedAt: null, paid: true });
  });

  it('shows a network problem when the relay fails', async () => {
    const controller = await started();
    relay.put.mockRejectedValueOnce(new Error('offline'));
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
    expect(relay.put).toHaveBeenCalledTimes(3);
  });

  it('sends nothing while the state is unknown', async () => {
    answer = () => null;
    const controller = await started();
    relay.put.mockClear();
    controller.toggle();
    await settle();
    expect(relay.put).not.toHaveBeenCalled();
  });

  it('takes back a command no hub picked up', async () => {
    const controller = await started();
    vi.useFakeTimers();
    relay.withdraw.mockResolvedValue(true);
    relay.awaitMessage.mockImplementation(
      (_id: string, _timeout: number, _accept: unknown, giveUp: Promise<boolean>) =>
        new Promise((resolve) => giveUp.then((yes) => yes && resolve(null)))
    );
    controller.refresh();
    await vi.advanceTimersByTimeAsync(5_000);
    expect(relay.withdraw).toHaveBeenCalledWith(expect.stringContaining('_c_'), expect.any(String));
    expect(controller.current).toMatchObject({ problem: 'offline', busy: false });
  });

  it('rejects a malformed hub code without asking the relay', async () => {
    store.loadPaired.mockResolvedValue(null);
    const controller = await started();
    await controller.pairWithCode('?');
    expect(controller.current.problem).toBe('bad_code');
    expect(relay.read).not.toHaveBeenCalled();
  });
});
