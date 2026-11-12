import { createRemoteJWKSet, type JWTVerifyGetKey } from 'jose';
import { authenticate } from './auth';
import { readBody } from './body';
import { type Action, checkout, license, type Settings } from './handlers';
import { HttpError, json } from './http';
import { isPage, page } from './pages';
import { StripeError, stripeClient } from './stripe';

export type Env = Settings & { FIREBASE_PROJECT_ID: string; JWKS_URL: string; STRIPE_SECRET_KEY: string };

export type Deps = { fetch: typeof fetch; keys: JWTVerifyGetKey; now: () => number };

const ACTIONS: Record<string, Action> = { '/checkout': checkout, '/license': license };

export async function handle(request: Request, env: Env, deps: Deps): Promise<Response> {
  try {
    return await route(request, env, deps);
  } catch (error) {
    if (error instanceof HttpError) return json(error.status, error.body);
    if (error instanceof StripeError) return json(502, { error: 'stripe' });
    console.error(error);
    return json(500, { error: 'internal' });
  }
}

async function route(request: Request, env: Env, deps: Deps): Promise<Response> {
  const { pathname } = new URL(request.url);
  if (request.method === 'GET' && isPage(pathname)) return page(pathname, request.headers.get('accept-language'));
  const action = request.method === 'POST' ? ACTIONS[pathname] : undefined;
  if (!action) return json(404, { error: 'not_found' });
  const account = await authenticate(request.headers.get('authorization'), env.FIREBASE_PROJECT_ID, deps.keys);
  const body = await readBody(request);
  const stripe = stripeClient(env.STRIPE_SECRET_KEY, deps.fetch);
  return action({ account, stripe, settings: env, now: deps.now() }, body);
}

let remote: { url: string; keys: JWTVerifyGetKey } | undefined;

function remoteKeys(url: string): JWTVerifyGetKey {
  if (remote?.url !== url) remote = { url, keys: createRemoteJWKSet(new URL(url)) };
  return remote.keys;
}

export default {
  fetch: (request: Request, env: Env) =>
    handle(request, env, { fetch: (input, init) => fetch(input, init), keys: remoteKeys(env.JWKS_URL), now: Date.now }),
} satisfies ExportedHandler<Env>;
