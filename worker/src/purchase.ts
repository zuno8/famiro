import type { CheckoutSession, PaymentIntent, SearchResult, Stripe } from './stripe';

export const MOVE_INTERVAL = 30 * 24 * 60 * 60 * 1000;

export type Refusal = { error: 'moved' } | { error: 'move_limit'; next: number };

export async function findPurchase(stripe: Stripe, uid: string, session?: string): Promise<PaymentIntent | undefined> {
  const candidates = session ? await fromSession(stripe, uid, session) : await fromSearch(stripe, uid);
  return candidates.find(notRefunded);
}

export async function claimHome(
  stripe: Stripe,
  purchase: PaymentIntent,
  home: string,
  move: boolean,
  now: number
): Promise<Refusal | undefined> {
  const current = purchase.metadata.home ?? '';
  if (current === home) return undefined;
  if (current === '') return setMetadata(stripe, purchase.id, { 'metadata[home]': home });
  if (!move) return { error: 'moved' };
  const next = Number(purchase.metadata.moved_at) + MOVE_INTERVAL;
  if (now < next) return { error: 'move_limit', next };
  return setMetadata(stripe, purchase.id, { 'metadata[home]': home, 'metadata[moved_at]': String(now) });
}

async function fromSession(stripe: Stripe, uid: string, id: string): Promise<PaymentIntent[]> {
  const session = await stripe.get<CheckoutSession>(`/checkout/sessions/${id}`, {
    'expand[]': 'payment_intent.latest_charge',
  });
  const paid = session.client_reference_id === uid && session.payment_status === 'paid';
  if (!paid || typeof session.payment_intent !== 'object' || session.payment_intent === null) return [];
  return [session.payment_intent];
}

async function fromSearch(stripe: Stripe, uid: string): Promise<PaymentIntent[]> {
  const result = await stripe.get<SearchResult<PaymentIntent>>('/payment_intents/search', {
    query: `metadata['uid']:'${uid}' AND status:'succeeded'`,
    'expand[]': 'data.latest_charge',
  });
  return result.data;
}

function notRefunded(purchase: PaymentIntent): boolean {
  const charge = purchase.latest_charge;
  return typeof charge === 'object' && charge !== null && charge.refunded !== true;
}

async function setMetadata(stripe: Stripe, id: string, form: Record<string, string>): Promise<undefined> {
  await stripe.post<PaymentIntent>(`/payment_intents/${id}`, form);
  return undefined;
}
