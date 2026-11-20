import type { Platform } from './core/wire';

interface HighEntropy {
  getHighEntropyValues(hints: string[]): Promise<{ model?: string }>;
}

export function platform(): Platform {
  const agent = navigator.userAgent;
  if (/iPhone|iPad|iPod/.test(agent) || (/Macintosh/.test(agent) && navigator.maxTouchPoints > 1)) return 'ios';
  if (/Android/.test(agent)) return 'android';
  return 'other';
}

export const macSafari = (): boolean => {
  const agent = navigator.userAgent;
  return /Macintosh/.test(agent) && /Version\/[\d.]+ Safari\//.test(agent) && navigator.maxTouchPoints <= 1;
};

export async function deviceName(): Promise<string> {
  const agent = navigator.userAgent;
  if (/iPad/.test(agent) || (/Macintosh/.test(agent) && navigator.maxTouchPoints > 1)) return 'iPad';
  if (/iPhone|iPod/.test(agent)) return 'iPhone';
  const data = (navigator as Navigator & { userAgentData?: HighEntropy }).userAgentData;
  const model = await data
    ?.getHighEntropyValues(['model'])
    .then((values) => values.model)
    .catch(() => undefined);
  if (model) return model;
  return /Android/.test(agent) ? 'Android' : 'Browser';
}

export const installed = (): boolean =>
  matchMedia('(display-mode: standalone)').matches ||
  (navigator as Navigator & { standalone?: boolean }).standalone === true;
