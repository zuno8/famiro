const COPY = {
  '/done': {
    en: 'Payment complete. Return to Famiro Hub.',
    ja: 'お支払いが完了しました。Famiro Hub に戻ってください。',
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
  const html = `<!doctype html><html lang="${lang}"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Famiro</title><p>${COPY[path][lang]}</p></html>`;
  return new Response(html, { headers: { 'content-type': 'text/html; charset=utf-8' } });
}

function language(header: string | null): Language {
  for (const part of (header ?? '').split(',')) {
    const primary = part.split(';')[0]?.trim().toLowerCase().split('-')[0];
    if (primary === 'ja' || primary === 'en') return primary;
  }
  return 'en';
}
