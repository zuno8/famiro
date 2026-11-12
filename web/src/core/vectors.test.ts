import { ed25519 } from '@noble/curves/ed25519.js';
import { describe, expect, it } from 'vitest';
import vectors from '../../../docs/vectors.json';
import { decode, encode } from './b64';
import { Channel } from './channel';
import { clientId, homeHash, keyPairFromPrivate, seal, sessionKeys, utf8 } from './crypto';
import { codeMailboxId, offerUri, openCodeOffer, pairingMac, pairingRequest, parseOffer } from './pairing';
import { ClientSession } from './session';

const client = keyPairFromPrivate(decode(vectors.clientPrivate));
const hub = keyPairFromPrivate(decode(vectors.hubPrivate));

describe('matches the Kotlin core', () => {
  it('derives the same keys and ids', () => {
    expect(encode(client.publicKey)).toBe(vectors.clientPublic);
    expect(encode(hub.publicKey)).toBe(vectors.hubPublic);
    expect(clientId(client.publicKey)).toBe(vectors.clientId);
    const keys = sessionKeys(client.privateKey, hub.publicKey, decode(vectors.homeId));
    expect(encode(keys.c2h)).toBe(vectors.c2h);
    expect(encode(keys.h2c)).toBe(vectors.h2c);
    expect(homeHash(vectors.homeId)).toBe(vectors.homeHash);
  });

  it('seals byte for byte like the hub expects', () => {
    const keys = sessionKeys(client.privateKey, hub.publicKey, decode(vectors.homeId));
    expect(encode(seal(keys.c2h, decode(vectors.nonce), utf8(vectors.aad), utf8(vectors.command)))).toBe(
      vectors.commandSealed
    );
    const envelope = new Channel(client, vectors.homeId, hub.publicKey).seal(
      'c2h',
      utf8(vectors.command),
      decode(vectors.nonce)
    );
    expect(envelope.ct).toBe(vectors.commandSealed);
  });

  it('computes the same pairing proof and offer', () => {
    const mac = pairingMac(
      decode(vectors.secret),
      vectors.homeId,
      vectors.clientPublic,
      vectors.pairName,
      vectors.pairPlatform
    );
    expect(encode(mac)).toBe(vectors.pairMac);
    const offer = parseOffer(vectors.offerUri);
    expect(offer && offerUri(offer)).toBe(vectors.offerUri);
    expect(codeMailboxId(vectors.code)).toBe(vectors.codeMailboxId);
    expect(openCodeOffer(vectors.codeOffer, vectors.code)?.homeId).toBe(vectors.homeId);
  });

  it('opens what the hub sealed', () => {
    const session = new ClientSession(client, vectors.homeId, hub.publicKey);
    expect(session.reply(vectors.reply, 42)).toEqual(JSON.parse(vectors.replyPlain));
    expect(session.reply(vectors.reply, 43)).toBeNull();
    expect(session.resetRequest(vectors.resetRequest, 1_763_870_000_000)?.code).toBe('0427');
  });

  it('accepts the same license signature', () => {
    const [payload, signature] = vectors.license.split('.');
    const publicKey = ed25519.getPublicKey(decode(vectors.licenseSeed));
    expect(ed25519.verify(decode(signature ?? ''), decode(payload ?? ''), publicKey)).toBe(true);
  });
});

describe('pairing request', () => {
  it('carries name and platform only inside the ciphertext', () => {
    const offer = parseOffer(vectors.offerUri);
    if (!offer) throw new Error('offer');
    const text = pairingRequest(offer, client, 'Khai iPhone', 'ios');
    expect(text).not.toContain('Khai');
    expect(text).not.toContain('ios');
    const request = JSON.parse(text);
    expect(request.pub).toBe(vectors.clientPublic);
    expect(request.env.client).toBe(vectors.clientId);
  });

  it('refuses foreign links', () => {
    expect(parseOffer('https://pair?h=a&k=b&s=c')).toBeNull();
    expect(parseOffer('famiro://pair?h=a')).toBeNull();
    expect(parseOffer('famiro://pair?h=a&k=!!&s=c')).toBeNull();
  });
});
