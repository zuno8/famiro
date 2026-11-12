import { describe, expect, it } from 'vitest';
import { call, FakeStripe, HOME, idToken } from './fakes';

const body = { home: HOME };

describe('auth', () => {
  it('refuses a missing token', async () => {
    expect(await call(new FakeStripe(), '/license', body, 'nope.nope.nope')).toEqual({
      status: 401,
      body: { error: 'unauthorized' },
    });
  });

  it('refuses anonymous users', async () => {
    const token = await idToken({ firebase: { sign_in_provider: 'anonymous' } });
    expect(await call(new FakeStripe(), '/license', body, token)).toEqual({
      status: 401,
      body: { error: 'unauthorized' },
    });
  });

  it('refuses an unverified email', async () => {
    const token = await idToken({ email_verified: false });
    expect(await call(new FakeStripe(), '/license', body, token)).toEqual({
      status: 403,
      body: { error: 'email_not_verified' },
    });
  });

  it('refuses another project audience', async () => {
    const token = await idToken({ aud: 'other-project' });
    expect((await call(new FakeStripe(), '/license', body, token)).status).toBe(401);
  });

  it('refuses a uid that cannot go into a search query', async () => {
    const token = await idToken({}, "x' OR 'a");
    const stripe = new FakeStripe();
    expect((await call(stripe, '/license', body, token)).status).toBe(401);
    expect(stripe.requests).toEqual([]);
  });
});
