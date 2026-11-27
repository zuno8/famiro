import { afterEach, describe, expect, it, vi } from 'vitest';
import { deviceName, macSafari, platform } from './device';

const IPHONE =
  'Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 Version/18.0 Mobile/15E148 Safari/604.1';
const IPAD = 'Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 Version/18.0 Safari/605.1.15';
const ANDROID = 'Mozilla/5.0 (Linux; Android 14; K) AppleWebKit/537.36 Chrome/131.0 Mobile Safari/537.36';
const WINDOWS = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131.0 Safari/537.36';

function browser(userAgent: string, maxTouchPoints = 0, model?: string) {
  const userAgentData = model === undefined ? undefined : { getHighEntropyValues: async () => ({ model }) };
  vi.stubGlobal('navigator', { userAgent, maxTouchPoints, userAgentData });
}

afterEach(() => {
  vi.unstubAllGlobals();
});

describe('platform', () => {
  it.each([
    [IPHONE, 5, 'ios'],
    [IPAD, 5, 'ios'],
    [IPAD, 0, 'other'],
    [ANDROID, 5, 'android'],
    [WINDOWS, 0, 'other'],
  ])('%s with %i touch points is %s', (agent, touch, expected) => {
    browser(agent, touch);
    expect(platform()).toBe(expected);
  });
});

describe('macSafari', () => {
  it('is true only for Safari on a Mac without touch', () => {
    browser(IPAD, 0);
    expect(macSafari()).toBe(true);
    browser(IPAD, 5);
    expect(macSafari()).toBe(false);
    browser(WINDOWS, 0);
    expect(macSafari()).toBe(false);
  });
});

describe('deviceName', () => {
  it('names Apple devices by kind', async () => {
    browser(IPHONE, 5);
    expect(await deviceName()).toBe('iPhone');
    browser(IPAD, 5);
    expect(await deviceName()).toBe('iPad');
  });

  it('uses the Android model when the browser tells it', async () => {
    browser(ANDROID, 5, 'Pixel 9');
    expect(await deviceName()).toBe('Pixel 9');
  });

  it('falls back to the platform when no model is known', async () => {
    browser(ANDROID, 5, '');
    expect(await deviceName()).toBe('Android');
    browser(WINDOWS, 0);
    expect(await deviceName()).toBe('Browser');
  });
});
