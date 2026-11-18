const HUB_LINK = 'intent://checkout#Intent;scheme=famirohub;end';

const BACK = { en: 'Return to Famiro Hub', ja: 'Famiro Hub に戻る' };

const COPY = {
  '/done': {
    en: 'Payment complete.',
    ja: 'お支払いが完了しました。',
  },
  '/cancel': {
    en: 'Payment cancelled.',
    ja: 'お支払いはキャンセルされました。',
  },
};

type Page = keyof typeof COPY;
type Language = 'en' | 'ja';

export function isPage(path: string): path is Page {
  return Object.hasOwn(COPY, path);
}

export function page(path: Page, acceptLanguage: string | null): Response {
  const lang = language(acceptLanguage);
  const html = `<!doctype html><html lang="${lang}"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Famiro</title><style>${STYLE}</style><p>${COPY[path][lang]}</p><a href="${HUB_LINK}">${BACK[lang]}</a><script>location.href=${JSON.stringify(HUB_LINK)}</script></html>`;
  return new Response(html, { headers: { 'content-type': 'text/html; charset=utf-8' } });
}

const STYLE =
  'body{margin:0;padding:48px 24px;font:17px/1.5 system-ui,sans-serif;text-align:center;background:#f5f6fa;color:#12151c}a{display:inline-block;margin-top:16px;padding:12px 28px;border-radius:24px;background:#17a673;color:#fff;text-decoration:none;font-weight:600}';

function language(header: string | null): Language {
  for (const part of (header ?? '').split(',')) {
    const primary = part.split(';')[0]?.trim().toLowerCase().split('-')[0];
    if (primary === 'ja' || primary === 'en') return primary;
  }
  return 'en';
}
