import { describe, expect, it } from 'vitest';
import { call, EMAIL, FakeStripe, HOME, UID } from './fakes';

const body = { home: HOME, platforms: { ios: 2, android: 1, other: 0 }, locale: 'en' };

describe('POST /checkout', () => {
  it('creates a session with the exact form fields', async () => {
    const stripe = new FakeStripe();
    expect(await call(stripe, '/checkout', body)).toEqual({
      status: 200,
      body: { url: 'https://pay/cs_new', session: 'cs_new' },
    });
    const [form] = stripe.posts('/checkout/sessions');
    expect(Object.fromEntries(form ?? [])).toEqual({
      mode: 'payment',
      'line_items[0][price]': 'price_123',
      'line_items[0][quantity]': '1',
      client_reference_id: UID,
      customer_email: EMAIL,
      locale: 'en',
      success_url: 'https://license.example/done?session={CHECKOUT_SESSION_ID}',
      cancel_url: 'https://license.example/cancel',
      'metadata[uid]': UID,
      'metadata[home]': HOME,
      'metadata[ios]': '2',
      'metadata[android]': '1',
      'metadata[other]': '0',
      'payment_intent_data[metadata][uid]': UID,
      'payment_intent_data[metadata][home]': HOME,
      'payment_intent_data[metadata][ios]': '2',
      'payment_intent_data[metadata][android]': '1',
      'payment_intent_data[metadata][other]': '0',
    });
  });

  it.each([
    ['ja', 'ja'],
    [undefined, 'auto'],
  ])('opens checkout in %s as %s', async (locale, expected) => {
    const stripe = new FakeStripe();
    await call(stripe, '/checkout', { ...body, locale });
    const [form] = stripe.posts('/checkout/sessions');
    expect(Object.fromEntries(form ?? []).locale).toBe(expected);
  });

  it('searches succeeded payments of the uid', async () => {
    const stripe = new FakeStripe();
    await call(stripe, '/checkout', body);
    const search = stripe.requests[0];
    expect(search?.path).toBe('/payment_intents/search');
    expect(search?.params.get('query')).toBe(`metadata['uid']:'${UID}' AND status:'succeeded'`);
    expect(search?.params.get('expand[]')).toBe('data.latest_charge');
  });

  it('refuses an account that already paid', async () => {
    const stripe = new FakeStripe();
    stripe.paid({ home: HOME });
    expect(await call(stripe, '/checkout', body)).toEqual({ status: 409, body: { error: 'already_paid' } });
    expect(stripe.posts('/checkout/sessions')).toEqual([]);
  });

  it('lets a refunded account buy again', async () => {
    const stripe = new FakeStripe();
    stripe.paid({ home: HOME }, true);
    expect((await call(stripe, '/checkout', body)).status).toBe(200);
  });

  it.each([
    { home: 'short', platforms: body.platforms },
    { home: `${HOME}=`, platforms: body.platforms },
    { home: HOME },
    { home: HOME, platforms: { ios: -1, android: 0, other: 0 } },
    { home: HOME, platforms: { ios: 1.5, android: 0, other: 0 } },
    { home: HOME, platforms: { ios: '1', android: 0, other: 0 } },
    { ...body, locale: 'fr' },
    { ...body, locale: 1 },
  ])('refuses a bad body %#', async (bad) => {
    const stripe = new FakeStripe();
    expect(await call(stripe, '/checkout', bad)).toEqual({ status: 400, body: { error: 'bad_request' } });
    expect(stripe.requests).toEqual([]);
  });

  it('answers 502 when Stripe fails', async () => {
    const stripe = new FakeStripe();
    stripe.failing = true;
    expect(await call(stripe, '/checkout', body)).toEqual({ status: 502, body: { error: 'stripe' } });
  });
});
