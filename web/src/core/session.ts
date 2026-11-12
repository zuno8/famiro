import { ProtocolError } from './b64';
import { Channel } from './channel';
import { type KeyPair, utf8 } from './crypto';
import { type Envelope, Mailbox, type Op, type Reply, type ResetRequest } from './wire';

const REQUEST_WINDOW_MS = 5 * 60_000;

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

  get requestId(): string {
    return Mailbox.request(this.homeId, this.clientId);
  }

  command(op: Op, seq: number, nowMs: number, ref?: string): string {
    const body = ref === undefined ? { op, seq, ts: nowMs } : { op, seq, ts: nowMs, ref };
    return JSON.stringify(this.channel.seal('c2h', utf8(JSON.stringify(body))));
  }

  reply(text: string, seq: number): Reply | null {
    const reply = this.openJson<Reply>(text);
    return reply && reply.seq === seq ? reply : null;
  }

  resetRequest(text: string, nowMs: number): ResetRequest | null {
    const request = this.openJson<ResetRequest>(text);
    return request && Math.abs(nowMs - request.ts) <= REQUEST_WINDOW_MS ? request : null;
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
