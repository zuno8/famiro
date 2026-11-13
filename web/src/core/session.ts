import { ProtocolError } from './b64';
import { Channel } from './channel';
import { type KeyPair, utf8 } from './crypto';
import { type Envelope, Mailbox, type Op, type Reply } from './wire';

export class ClientSession {
  private readonly channel: Channel;

  constructor(
    keys: KeyPair,
    readonly homeId: string,
    hubPublic: Uint8Array
  ) {
    this.channel = new Channel(keys, homeId, hubPublic);
  }

  get clientId(): string {
    return this.channel.clientId;
  }

  get commandId(): string {
    return Mailbox.command(this.homeId, this.clientId);
  }

  get replyId(): string {
    return Mailbox.reply(this.homeId, this.clientId);
  }

  command(op: Op, seq: number, nowMs: number): string {
    return JSON.stringify(this.channel.seal('c2h', utf8(JSON.stringify({ op, seq, ts: nowMs }))));
  }

  reply(text: string, seq: number): Reply | null {
    const reply = this.openJson<Reply>(text);
    return reply && reply.seq === seq ? reply : null;
  }

  private openJson<T>(text: string): T | null {
    try {
      const envelope = JSON.parse(text) as Envelope;
      return JSON.parse(new TextDecoder().decode(this.channel.open(envelope, 'h2c'))) as T;
    } catch (error) {
      if (error instanceof ProtocolError || error instanceof SyntaxError || error instanceof TypeError) return null;
      throw error;
    }
  }
}

export const nextSeq = (last: number, nowMs: number): number => Math.max(last + 1, nowMs);
