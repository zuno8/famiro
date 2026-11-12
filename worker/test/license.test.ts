import { ed25519 } from '@noble/curves/ed25519.js';
import { describe, expect, it } from 'vitest';
import { decode, encode } from '../src/base64url';
import { signLicense } from '../src/license';
import { HOME, NOW, SEED } from './fakes';

const FIXED_TOKEN =
  'eyJob21lIjoiQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQSIsInByb2R1Y3QiOiJmYW1pcm8iLCJpc3N1ZWQiOjE3NjM4NzAwMDAwMDB9.tc5XXl2zLqsuINfTmOAsQhYCEkWXEuHkL0c8ZQT-bpB8IgvgP7iuFuPrOiwjNMTmrsPdpSDT_EbEvH1WC_-CAw';
const FIXED_PUBLIC_KEY = 'iojj3XQJ8ZX9UtstPLpdcspnCb8dlBIb83SIAbQPb1w';

describe('signLicense', () => {
  it('signs the exact payload with the seed', () => {
    const [payload, signature] = signLicense(HOME, NOW, SEED).split('.') as [string, string];
    const bytes = decode(payload);
    expect(new TextDecoder().decode(bytes)).toBe(`{"home":"${HOME}","product":"famiro","issued":${NOW}}`);
    expect(ed25519.verify(decode(signature), bytes, ed25519.getPublicKey(SEED))).toBe(true);
  });

  it('uses base64url without padding', () => {
    expect(signLicense(HOME, NOW, SEED)).toMatch(/^[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+$/);
  });

  it('fixed vector', () => {
    expect(signLicense(HOME, NOW, SEED)).toBe(FIXED_TOKEN);
    expect(encode(ed25519.getPublicKey(SEED))).toBe(FIXED_PUBLIC_KEY);
  });
});
