const API = 'https://api.stripe.com/v1';

export type Charge = { refunded: boolean };

export type PaymentIntent = {
  id: string;
  metadata: Record<string, string>;
  latest_charge: Charge | string | null;
};

export type CheckoutSession = {
  id: string;
  url: string | null;
  client_reference_id: string | null;
  payment_status: string;
  payment_intent: PaymentIntent | string | null;
};

export type SearchResult<T> = { data: T[] };

export type Params = Record<string, string>;

export type Stripe = {
  get<T>(path: string, params: Params): Promise<T>;
  post<T>(path: string, form: Params): Promise<T>;
};

export class StripeError extends Error {}

export function stripeClient(key: string, fetcher: typeof fetch): Stripe {
  const call = async <T>(path: string, init: RequestInit): Promise<T> => {
    const response = await fetcher(`${API}${path}`, {
      ...init,
      headers: { authorization: `Bearer ${key}` },
    }).catch((cause: unknown) => {
      throw new StripeError('fetch failed', { cause });
    });
    if (!response.ok) throw new StripeError(`${init.method} ${path}: ${response.status}`);
    return (await response.json()) as T;
  };
  return {
    get: <T>(path: string, params: Params) => call<T>(`${path}?${new URLSearchParams(params)}`, { method: 'GET' }),
    post: <T>(path: string, form: Params) => call<T>(path, { method: 'POST', body: new URLSearchParams(form) }),
  };
}
