import { mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { markdown } from './markdown';

const pages: { source: string; path: string; lang: 'en' | 'ja'; other?: string }[] = [
  { source: 'hub.en', path: 'hub', lang: 'en' },
  { source: 'terms.en', path: 'terms', lang: 'en', other: '/ja/terms' },
  { source: 'terms.ja', path: 'ja/terms', lang: 'ja', other: '/terms' },
  { source: 'privacy.en', path: 'privacy', lang: 'en', other: '/ja/privacy' },
  { source: 'privacy.ja', path: 'ja/privacy', lang: 'ja', other: '/privacy' },
  { source: 'guide.en', path: 'guide', lang: 'en', other: '/ja/guide' },
  { source: 'guide.ja', path: 'ja/guide', lang: 'ja', other: '/guide' },
  { source: 'costs.en', path: 'costs', lang: 'en', other: '/ja/costs' },
  { source: 'costs.ja', path: 'ja/costs', lang: 'ja', other: '/costs' },
];

const style = `:root{--bg:#f5f6fa;--text:#12151c;--muted:#6b7280;--accent:#17a673;color-scheme:light}
@media (prefers-color-scheme:dark){:root{--bg:#0d1015;--text:#e9ecf2;--muted:#8a93a3;--accent:#2cc78e;color-scheme:dark}}
body{margin:0;background:var(--bg);color:var(--text);font:16px/1.65 system-ui,-apple-system,"Hiragino Sans","Noto Sans JP",sans-serif}
main{max-width:720px;margin:0 auto;padding:24px 16px 64px}h1{font-size:28px;line-height:1.3}h2{font-size:20px;margin-top:32px}
a{color:var(--accent)}nav{display:flex;justify-content:space-between;color:var(--muted);font-size:14px}`;

for (const page of pages) {
  const body = markdown(readFileSync(new URL(`../content/${page.source}.md`, import.meta.url), 'utf8'));
  const title = /<h1>(.*?)<\/h1>/.exec(body)?.[1] ?? 'Famiro';
  const switcher = page.other ? `<a href="${page.other}">${page.lang === 'en' ? '日本語' : 'English'}</a>` : '';
  const html = `<!doctype html><html lang="${page.lang}"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>${title} · Famiro</title><link rel="icon" href="/icon.svg" type="image/svg+xml"><style>${style}</style></head>
<body><main><nav><a href="/">Famiro</a>${switcher}</nav>
${body}
</main></body></html>
`;
  const dir = new URL(`../public/${page.path}/`, import.meta.url);
  mkdirSync(dir, { recursive: true });
  writeFileSync(new URL('index.html', dir), html);
}
