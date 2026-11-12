import { chacha20poly1305 } from '@noble/ciphers/chacha.js';
import { x25519 } from '@noble/curves/ed25519.js';
import { hkdf } from '@noble/hashes/hkdf.js';
import { hmac as nobleHmac } from '@noble/hashes/hmac.js';
import { sha256 } from '@noble/hashes/sha2.js';
import { randomBytes as nobleRandom } from '@noble/hashes/utils.js';
import { encode, ProtocolError } from './b64';

export const KEY_BYTES = 32;
export const NONCE_BYTES = 12;

export type Direction = 'c2h' | 'h2c';

export interface KeyPair {
  privateKey: Uint8Array;
  publicKey: Uint8Array;
}

export interface SessionKeys {
  c2h: Uint8Array;
  h2c: Uint8Array;
}

const text = new TextEncoder();

export const utf8 = (value: string): Uint8Array => text.encode(value);

export const randomBytes = (size: number): Uint8Array => nobleRandom(size);

export function keyPairFromPrivate(privateKey: Uint8Array): KeyPair {
  return { privateKey, publicKey: x25519.getPublicKey(privateKey) };
}

export const generateKeyPair = (): KeyPair => keyPairFromPrivate(randomBytes(KEY_BYTES));

export function sessionKeys(privateKey: Uint8Array, peerPublic: Uint8Array, homeId: Uint8Array): SessionKeys {
  if (peerPublic.length !== KEY_BYTES) throw new ProtocolError('bad public key');
  let shared: Uint8Array;
  try {
    shared = x25519.getSharedSecret(privateKey, peerPublic);
  } catch {
    throw new ProtocolError('weak public key');
  }
  return {
    c2h: hkdf(sha256, shared, homeId, utf8('famiro/1 c2h'), KEY_BYTES),
    h2c: hkdf(sha256, shared, homeId, utf8('famiro/1 h2c'), KEY_BYTES),
  };
}

export function seal(key: Uint8Array, nonce: Uint8Array, aad: Uint8Array, plaintext: Uint8Array): Uint8Array {
  if (nonce.length !== NONCE_BYTES) throw new ProtocolError('bad nonce');
  return chacha20poly1305(key, nonce, aad).encrypt(plaintext);
}

export function open(key: Uint8Array, nonce: Uint8Array, aad: Uint8Array, ciphertext: Uint8Array): Uint8Array {
  if (nonce.length !== NONCE_BYTES) throw new ProtocolError('bad nonce');
  try {
    return chacha20poly1305(key, nonce, aad).decrypt(ciphertext);
  } catch {
    throw new ProtocolError('decrypt failed');
  }
}

export const hmac = (key: Uint8Array, message: Uint8Array): Uint8Array => nobleHmac(sha256, key, message);

export const digest = (value: string): Uint8Array => sha256(utf8(value));

export const clientId = (publicKey: Uint8Array): string => encode(sha256(publicKey).slice(0, 16));

export const homeHash = (homeId: string): string => encode(digest(homeId));
