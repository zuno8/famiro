import { decode, encode, ProtocolError } from './b64';
import { Channel } from './channel';
import { digest, hmac, type KeyPair, open, utf8 } from './crypto';
import type { Platform } from './wire';

export interface PairingOffer {
  homeId: string;
  hubPublic: Uint8Array;
  secret: Uint8Array;
  pass: string;
}

export const NAME_MAX = 40;

export function parseOffer(uri: string): PairingOffer | null {
  const match = /^famiro:\/\/pair\?(.*)$/.exec(uri.trim());
  if (!match) return null;
  const params = new Map(
    (match[1] ?? '').split('&').flatMap((pair) => {
      const at = pair.indexOf('=');
      return at < 0 ? [] : [[pair.slice(0, at), pair.slice(at + 1)] as const];
    })
  );
  const home = params.get('h');
  const hub = params.get('k');
  const secret = params.get('s');
  const pass = params.get('p');
  if (!home || !hub || !secret || !pass) return null;
  try {
    return { homeId: home, hubPublic: decode(hub), secret: decode(secret), pass };
  } catch {
    return null;
  }
}

export const offerUri = (offer: PairingOffer): string =>
  `famiro://pair?h=${offer.homeId}&k=${encode(offer.hubPublic)}&s=${encode(offer.secret)}&p=${offer.pass}`;

export function pairingRequest(offer: PairingOffer, client: KeyPair, name: string, platform: Platform): string {
  const pub = encode(client.publicKey);
  const mac = encode(pairingMac(offer.secret, offer.homeId, pub, name, platform));
  const hello = utf8(JSON.stringify({ name, platform, mac }));
  const env = new Channel(client, offer.homeId, offer.hubPublic).seal('c2h', hello);
  return JSON.stringify({ pub, env });
}

export const pairingMac = (secret: Uint8Array, home: string, pub: string, name: string, platform: string): Uint8Array =>
  hmac(secret, utf8(`famiro/1 pair|${home}|${pub}|${name}|${platform}`));

const ALPHABET = '0123456789ABCDEFGHJKMNPQRSTVWXYZ';
const CODE_LENGTH = 10;
const CODE_AAD = utf8('famiro/1 code');

export function normalizeCode(input: string): string | null {
  const cleaned = [...input.toUpperCase()]
    .filter((char) => char !== '-' && !/\s/.test(char))
    .map((char) => (char === 'O' ? '0' : char === 'I' || char === 'L' ? '1' : char))
    .join('');
  if (cleaned.length !== CODE_LENGTH || [...cleaned].some((char) => !ALPHABET.includes(char))) return null;
  return cleaned;
}

export const codeId = (code: string): string => encode(digest(`famiro/1 code-id|${code}`).slice(0, 16));

export const codeMailboxId = (code: string): string => `${codeId(code)}_o`;

export function openCodeOffer(sealed: string, code: string): PairingOffer | null {
  const parts = sealed.split('.');
  if (parts.length !== 2) return null;
  try {
    const plain = open(digest(`famiro/1 code-key|${code}`), decode(parts[0] ?? ''), CODE_AAD, decode(parts[1] ?? ''));
    return parseOffer(new TextDecoder().decode(plain));
  } catch (error) {
    if (error instanceof ProtocolError) return null;
    throw error;
  }
}
