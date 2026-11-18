import { describe, expect, it } from 'vitest';
import { handle } from '../src/index';
import { ENV, FakeStripe } from './fakes';

async function get(path: string, acceptLanguage?: string): Promise<Response> {
  const headers = acceptLanguage ? { 'accept-language': acceptLanguage } : undefined;
  const deps = { fetch: new FakeStripe().fetch, keys: () => Promise.reject(new Error('unused')), now: Date.now };
  return handle(new Request(`https://worker.example${path}`, { headers }), ENV, deps);
}

describe('routes', () => {
  it.each([
    ['/done', undefined, 'Payment complete.', 'Return to Famiro Hub'],
    ['/done', 'ja-JP,ja;q=0.9,en;q=0.8', 'お支払いが完了しました。', 'Famiro Hub に戻る'],
    ['/done', 'fr,en-US;q=0.8,ja;q=0.5', 'Payment complete.', 'Return to Famiro Hub'],
    ['/cancel', 'en', 'Payment cancelled.', 'Return to Famiro Hub'],
    ['/cancel', 'de, ja', 'お支払いはキャンセルされました。', 'Famiro Hub に戻る'],
  ])('GET %s with %s', async (path, lang, line, back) => {
    const response = await get(path, lang);
    expect(response.headers.get('content-type')).toBe('text/html; charset=utf-8');
    const html = await response.text();
    expect(html).toContain(`<p>${line}</p><a href="intent://checkout#Intent;scheme=famirohub;end">${back}</a>`);
    expect(html).toContain('<script>location.href="intent://checkout#Intent;scheme=famirohub;end"</script>');
  });

  it.each(['/', '/nope', '/checkout'])('answers 404 for GET %s', async (path) => {
    const response = await get(path);
    expect(response.status).toBe(404);
    expect(await response.json()).toEqual({ error: 'not_found' });
  });
});
