import type { Reply } from './wire';

export class HubClock {
  constructor(public offsetMs = 0) {}

  now(localMs: number): number {
    return localMs + this.offsetMs;
  }

  learn(reply: Reply, receivedLocalMs: number): void {
    this.offsetMs = reply.ts - receivedLocalMs;
  }
}

export class Backoff {
  private waitMs = 0;
  private untilMs = 0;

  constructor(
    private readonly clock: () => number,
    private readonly firstMs = 30_000,
    private readonly maxMs = 5 * 60_000
  ) {}

  fail(): void {
    this.waitMs = this.waitMs === 0 ? this.firstMs : Math.min(this.waitMs * 2, this.maxMs);
    this.untilMs = this.clock() + this.waitMs;
  }

  reset(): void {
    this.waitMs = 0;
    this.untilMs = 0;
  }

  remainingMs(): number {
    return Math.max(0, this.untilMs - this.clock());
  }
}
