import { createLocalJWKSet, exportJWK, generateKeyPair, type JWTPayload, SignJWT } from 'jose';
import { encode } from '../src/base64url';
import { type Deps, type Env, handle } from '../src/index';
import type { CheckoutSession, PaymentIntent } from '../src/stripe';

export const PROJECT = 'test-project';
export const UID = 'user1';
export const EMAIL = 'user1@example.com';
export const HOME = 'A'.repeat(43);
export const OTHER_HOME = 'B'.repeat(43);
export const NOW = 1763870000000;
export const SEED = new Uint8Array(32).fill(1);
export const STRIPE_KEY = 'sk_test_fake';

export const ENV: Env = {
  FIREBASE_PROJECT_ID: PROJECT,
  STRIPE_PRICE_ID: 'price_123',
  PUBLIC_URL: 'https://license.example',
  JWKS_URL: 'https://jwks.example',
  STRIPE_SECRET_KEY: STRIPE_KEY,
  LICENSE_PRIVATE_KEY: encode(SEED),
};

export type Recorded = { method: string; path: string; params: URLSearchParams };

export class FakeStripe {
  intents: PaymentIntent[] = [];
  sessions = new Map<string, CheckoutSession>();
  requests: Recorded[] = [];
  failing = false;

  fetch = async (input: RequestInfo | URL, init?: RequestInit): Promise<Response> => {
    const request = new Request(input, init);
    const url = new URL(request.url);
    if (request.headers.get('authorization') !== `Bearer ${STRIPE_KEY}`) return reply(401, {});
    const params = request.method === 'POST' ? new URLSearchParams(await request.text()) : url.searchParams;
    const path = url.pathname.replace(/^\/v1/, '');
    this.requests.push({ method: request.method, path, params });
    if (this.failing) return reply(500, {});
    return this.route(request.method, path, params);
  };

  paid(metadata: Record<string, string>, refunded = false): PaymentIntent {
    const intent = {
      id: `pi_${this.intents.length + 1}`,
      metadata: { uid: UID, ...metadata },
      latest_charge: { refunded },
    };
    this.intents.push(intent);
    return intent;
  }

  posts(path: string): URLSearchParams[] {
    return this.requests.filter((r) => r.method === 'POST' && r.path === path).map((r) => r.params);
  }

  private route(method: string, path: string, params: URLSearchParams): Response {
    if (method === 'GET' && path === '/payment_intents/search') return this.search(params);
    if (method === 'POST' && path === '/checkout/sessions')
      return reply(200, { id: 'cs_new', url: 'https://pay/cs_new' });
    const session = path.match(/^\/checkout\/sessions\/(.+)$/)?.[1];
    if (method === 'GET' && session) return this.session(session);
    const intent = path.match(/^\/payment_intents\/(.+)$/)?.[1];
    if (method === 'POST' && intent) return this.update(intent, params);
    return reply(404, {});
  }

  private search(params: URLSearchParams): Response {
    const uid = params.get('query')?.match(/^metadata\['uid'\]:'(\w+)' AND status:'succeeded'$/)?.[1];
    return reply(200, { data: this.intents.filter((i) => i.metadata.uid === uid) });
  }

  private session(id: string): Response {
    const session = this.sessions.get(id);
    return session ? reply(200, session) : reply(404, {});
  }

  private update(id: string, params: URLSearchParams): Response {
    const intent = this.intents.find((i) => i.id === id);
    if (!intent) return reply(404, {});
    for (const [key, value] of params) {
      const field = key.match(/^metadata\[(\w+)\]$/)?.[1];
      if (field) intent.metadata[field] = value;
    }
    return reply(200, intent);
  }
}

function reply(status: number, body: unknown): Response {
  return new Response(JSON.stringify(body), { status, headers: { 'content-type': 'application/json' } });
}

const { privateKey, publicKey } = await generateKeyPair('RS256');
const keys = createLocalJWKSet({ keys: [{ ...(await exportJWK(publicKey)), kid: 'k1', alg: 'RS256' }] });

export function idToken(claims: JWTPayload = {}, subject = UID): Promise<string> {
  return new SignJWT({
    iss: `https://securetoken.google.com/${PROJECT}`,
    aud: PROJECT,
    sub: subject,
    email: EMAIL,
    email_verified: true,
    firebase: { sign_in_provider: 'password' },
    ...claims,
  })
    .setProtectedHeader({ alg: 'RS256', kid: 'k1' })
    .setIssuedAt()
    .setExpirationTime('1h')
    .sign(privateKey);
}

export async function call(
  stripe: FakeStripe,
  path: string,
  body: unknown,
  token?: string,
  now = NOW
): Promise<{ status: number; body: Record<string, unknown> }> {
  const deps: Deps = { fetch: stripe.fetch, keys, now: () => now };
  const request = new Request(`https://worker.example${path}`, {
    method: 'POST',
    headers: { authorization: `Bearer ${token ?? (await idToken())}` },
    body: JSON.stringify(body),
  });
  const response = await handle(request, ENV, deps);
  return { status: response.status, body: (await response.json()) as Record<string, unknown> };
}
