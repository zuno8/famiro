import { ed25519 } from '@noble/curves/ed25519.js';
import { describe, expect, it } from 'vitest';
import { decode } from '../src/base64url';
import { MOVE_INTERVAL } from '../src/purchase';
import { call, FakeStripe, HOME, NOW, OTHER_HOME, SEED } from './fakes';

function payload(license: unknown): unknown {
  const [body, signature] = String(license).split('.') as [string, string];
  expect(ed25519.verify(decode(signature), decode(body), ed25519.getPublicKey(SEED))).toBe(true);
  return JSON.parse(new TextDecoder().decode(decode(body)));
}

describe('POST /license', () => {
  it('binds the first home and issues a license for it', async () => {
    const stripe = new FakeStripe();
    const intent = stripe.paid({});
    const result = await call(stripe, '/license', { home: HOME });
    expect(result.status).toBe(200);
    expect(payload(result.body.license)).toEqual({ home: HOME, product: 'famiro', issued: NOW });
    expect(intent.metadata.home).toBe(HOME);
    expect(Object.fromEntries(stripe.posts('/payment_intents/pi_1')[0] ?? [])).toEqual({ 'metadata[home]': HOME });
  });

  it('issues a license for the same home without touching Stripe metadata', async () => {
    const stripe = new FakeStripe();
    stripe.paid({ home: HOME });
    const result = await call(stripe, '/license', { home: HOME });
    expect(result.status).toBe(200);
    expect(payload(result.body.license)).toEqual({ home: HOME, product: 'famiro', issued: NOW });
    expect(stripe.posts('/payment_intents/pi_1')).toEqual([]);
  });

  it('answers moved for another home without move', async () => {
    const stripe = new FakeStripe();
    stripe.paid({ home: HOME });
    expect(await call(stripe, '/license', { home: OTHER_HOME })).toEqual({ status: 409, body: { error: 'moved' } });
  });

  it('limits moves to one per 30 days', async () => {
    const stripe = new FakeStripe();
    const movedAt = NOW - MOVE_INTERVAL + 1000;
    stripe.paid({ home: HOME, moved_at: String(movedAt) });
    expect(await call(stripe, '/license', { home: OTHER_HOME, move: true })).toEqual({
      status: 429,
      body: { error: 'move_limit', next: movedAt + MOVE_INTERVAL },
    });
    expect(stripe.posts('/payment_intents/pi_1')).toEqual([]);
  });

  it('moves to another home after 30 days', async () => {
    const stripe = new FakeStripe();
    const intent = stripe.paid({ home: HOME, moved_at: String(NOW - MOVE_INTERVAL) });
    const result = await call(stripe, '/license', { home: OTHER_HOME, move: true });
    expect(result.status).toBe(200);
    expect(payload(result.body.license)).toEqual({ home: OTHER_HOME, product: 'famiro', issued: NOW });
    expect(intent.metadata).toMatchObject({ home: OTHER_HOME, moved_at: String(NOW) });
  });

  it('moves a purchase that never moved', async () => {
    const stripe = new FakeStripe();
    const intent = stripe.paid({ home: HOME });
    expect((await call(stripe, '/license', { home: OTHER_HOME, move: true })).status).toBe(200);
    expect(intent.metadata.home).toBe(OTHER_HOME);
  });

  it('never counts a refunded charge', async () => {
    const stripe = new FakeStripe();
    stripe.paid({ home: HOME }, true);
    expect(await call(stripe, '/license', { home: HOME })).toEqual({ status: 402, body: { error: 'not_paid' } });
  });

  it('takes the first purchase that is not refunded', async () => {
    const stripe = new FakeStripe();
    stripe.paid({ home: OTHER_HOME }, true);
    stripe.paid({ home: HOME });
    expect((await call(stripe, '/license', { home: HOME })).status).toBe(200);
  });

  it('answers not_paid without a purchase', async () => {
    expect(await call(new FakeStripe(), '/license', { home: HOME })).toEqual({
      status: 402,
      body: { error: 'not_paid' },
    });
  });

  it('finds the purchase by checkout session', async () => {
    const stripe = new FakeStripe();
    const intent = stripe.paid({});
    stripe.sessions.set('cs_1', {
      id: 'cs_1',
      url: null,
      client_reference_id: 'user1',
      payment_status: 'paid',
      payment_intent: intent,
    });
    const result = await call(stripe, '/license', { home: HOME, session: 'cs_1' });
    expect(result.status).toBe(200);
    expect(stripe.requests[0]?.path).toBe('/checkout/sessions/cs_1');
    expect(stripe.requests[0]?.params.get('expand[]')).toBe('payment_intent.latest_charge');
  });

  it('answers not_paid for a session of another uid', async () => {
    const stripe = new FakeStripe();
    stripe.sessions.set('cs_1', {
      id: 'cs_1',
      url: null,
      client_reference_id: 'someoneElse',
      payment_status: 'paid',
      payment_intent: stripe.paid({}),
    });
    expect(await call(stripe, '/license', { home: HOME, session: 'cs_1' })).toEqual({
      status: 402,
      body: { error: 'not_paid' },
    });
  });

  it('answers not_paid for an unpaid session', async () => {
    const stripe = new FakeStripe();
    stripe.sessions.set('cs_1', {
      id: 'cs_1',
      url: null,
      client_reference_id: 'user1',
      payment_status: 'unpaid',
      payment_intent: null,
    });
    expect((await call(stripe, '/license', { home: HOME, session: 'cs_1' })).status).toBe(402);
  });

  it.each([{}, { home: 'x'.repeat(42) }, { home: `${HOME}!`.slice(1) }, { home: HOME, session: '../x' }])(
    'refuses a bad body %#',
    async (bad) => {
      expect(await call(new FakeStripe(), '/license', bad)).toEqual({ status: 400, body: { error: 'bad_request' } });
    }
  );

  it('answers 502 when Stripe fails', async () => {
    const stripe = new FakeStripe();
    stripe.failing = true;
    expect(await call(stripe, '/license', { home: HOME })).toEqual({ status: 502, body: { error: 'stripe' } });
  });
});
