import type { Account } from './auth';
import { decode } from './base64url';
import { type Body, readHome, readLocale, readPlatforms, readSession } from './body';
import { HttpError, json } from './http';
import { signLicense } from './license';
import { claimHome, findPurchase } from './purchase';
import type { CheckoutSession, Params, Stripe } from './stripe';

export type Settings = { STRIPE_PRICE_ID: string; PUBLIC_URL: string; LICENSE_PRIVATE_KEY: string };

export type Context = { account: Account; stripe: Stripe; settings: Settings; now: number };

export type Action = (context: Context, body: Body) => Promise<Response>;

const REFUSAL_STATUS = { moved: 409, move_limit: 429 };

export async function checkout({ account, stripe, settings }: Context, body: Body): Promise<Response> {
  const home = readHome(body);
  const platforms = readPlatforms(body);
  const locale = readLocale(body);
  if (await findPurchase(stripe, account.uid)) throw new HttpError(409, { error: 'already_paid' });
  const metadata = {
    uid: account.uid,
    home,
    ios: String(platforms.ios),
    android: String(platforms.android),
    other: String(platforms.other),
  };
  const session = await stripe.post<CheckoutSession>('/checkout/sessions', {
    mode: 'payment',
    'line_items[0][price]': settings.STRIPE_PRICE_ID,
    'line_items[0][quantity]': '1',
    client_reference_id: account.uid,
    customer_email: account.email,
    locale,
    success_url: `${settings.PUBLIC_URL}/done?session={CHECKOUT_SESSION_ID}`,
    cancel_url: `${settings.PUBLIC_URL}/cancel`,
    ...nested('metadata', metadata),
    ...nested('payment_intent_data[metadata]', metadata),
  });
  return json(200, { url: session.url, session: session.id });
}

export async function license({ account, stripe, settings, now }: Context, body: Body): Promise<Response> {
  const home = readHome(body);
  const session = readSession(body);
  const seed = decode(settings.LICENSE_PRIVATE_KEY);
  const purchase = await findPurchase(stripe, account.uid, session);
  if (!purchase) throw new HttpError(402, { error: 'not_paid' });
  const refusal = await claimHome(stripe, purchase, home, body.move === true, now);
  if (refusal) throw new HttpError(REFUSAL_STATUS[refusal.error], refusal);
  return json(200, { license: signLicense(home, now, seed) });
}

function nested(prefix: string, values: Params): Params {
  return Object.fromEntries(Object.entries(values).map(([key, value]) => [`${prefix}[${key}]`, value]));
}
