import { ed25519 } from '@noble/curves/ed25519.js';
import { encode } from './base64url';

export const PRODUCT = 'famiro';

export function signLicense(home: string, issued: number, seed: Uint8Array): string {
  const payload = new TextEncoder().encode(JSON.stringify({ home, product: PRODUCT, issued }));
  return `${encode(payload)}.${encode(ed25519.sign(payload, seed))}`;
}
