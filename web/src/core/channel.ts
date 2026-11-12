import { decode, encode, ProtocolError } from './b64';
import {
  clientId as clientIdOf,
  type Direction,
  type KeyPair,
  NONCE_BYTES,
  open,
  randomBytes,
  type SessionKeys,
  seal,
  sessionKeys,
  utf8,
} from './crypto';
import { type Envelope, PROTOCOL_VERSION } from './wire';

export class Channel {
  readonly clientId: string;
  private readonly keys: SessionKeys;

  constructor(
    client: KeyPair,
    private readonly homeId: string,
    hubPublic: Uint8Array
  ) {
    this.clientId = clientIdOf(client.publicKey);
    this.keys = sessionKeys(client.privateKey, hubPublic, decode(homeId));
  }

  seal(direction: Direction, plaintext: Uint8Array, nonce: Uint8Array = randomBytes(NONCE_BYTES)): Envelope {
    const ct = seal(this.keys[direction], nonce, this.aad(direction), plaintext);
    return {
      v: PROTOCOL_VERSION,
      home: this.homeId,
      client: this.clientId,
      dir: direction,
      n: encode(nonce),
      ct: encode(ct),
    };
  }

  open(envelope: Envelope, direction: Direction): Uint8Array {
    if (envelope.v !== PROTOCOL_VERSION) throw new ProtocolError('unsupported version');
    if (envelope.home !== this.homeId || envelope.client !== this.clientId) throw new ProtocolError('wrong channel');
    if (envelope.dir !== direction) throw new ProtocolError('wrong direction');
    return open(this.keys[direction], decode(envelope.n), this.aad(direction), decode(envelope.ct));
  }

  private aad(direction: Direction): Uint8Array {
    return utf8(`famiro/1|${this.homeId}|${this.clientId}|${direction}`);
  }
}
