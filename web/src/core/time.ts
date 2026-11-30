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

const WARNING_DAYS = 30;

export const freeDisplay = (until: string): string => until.replaceAll('-', '/');

export function freeEndingSoon(until: string, todayMs: number): boolean {
  const end = Date.parse(`${until}T00:00:00Z`);
  if (Number.isNaN(end)) return false;
  const today = Date.parse(`${new Date(todayMs).toISOString().slice(0, 10)}T00:00:00Z`);
  return today + WARNING_DAYS * 86_400_000 >= end;
}
