import { config } from './config';

export interface Answer {
  ok: boolean;
  body: Record<string, unknown>;
}

async function post(path: string, body: unknown): Promise<Answer> {
  const response = await fetch(`${config.apiBase}${path}`, {
    method: 'POST',
    headers: { 'content-type': 'application/json' },
    body: JSON.stringify(body),
  });
  const parsed = (await response.json().catch(() => ({}))) as Record<string, unknown>;
  return { ok: response.ok, body: parsed };
}

export const pair = (pass: string, home: string, request: string, platform: string) =>
  post('/token', { pass, home, request, platform });

export const offer = (id: string, turnstile: string) => post('/offer', { id, turnstile });
