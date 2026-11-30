import { useEffect, useRef } from 'preact/hooks';
import { config } from './config';

interface TurnstileApi {
  render(element: HTMLElement, options: { sitekey: string; callback: (token: string) => void }): string;
  remove(id: string): void;
}

declare global {
  interface Window {
    turnstile?: TurnstileApi;
  }
}

const SCRIPT = 'https://challenges.cloudflare.com/turnstile/v0/api.js?render=explicit';
let loading: Promise<TurnstileApi> | null = null;

function load(): Promise<TurnstileApi> {
  loading ??= new Promise((resolve, reject) => {
    const script = document.createElement('script');
    script.src = SCRIPT;
    script.async = true;
    script.onload = () => (window.turnstile ? resolve(window.turnstile) : reject(new Error('turnstile')));
    script.onerror = () => {
      loading = null;
      reject(new Error('turnstile'));
    };
    document.head.appendChild(script);
  });
  return loading;
}

export function Turnstile({ onToken }: { onToken: (token: string) => void }) {
  const box = useRef<HTMLDivElement>(null);
  useEffect(() => {
    let widget: string | null = null;
    let api: TurnstileApi | null = null;
    let gone = false;
    load()
      .then((loaded) => {
        if (gone || !box.current) return;
        api = loaded;
        widget = loaded.render(box.current, { sitekey: config.turnstileSiteKey, callback: onToken });
      })
      .catch(() => undefined);
    return () => {
      gone = true;
      if (api && widget) api.remove(widget);
    };
  }, [onToken]);
  return <div class="turnstile" ref={box} />;
}
