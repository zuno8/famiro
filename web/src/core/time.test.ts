import { describe, expect, it } from 'vitest';
import { Backoff, freeDisplay, freeEndingSoon, HubClock } from './time';
import { nextSlotCount, utcDay } from './wire';

const at = (day: string) => Date.parse(`${day}T12:00:00Z`);

describe('HubClock', () => {
  it('stamps in hub time from the last reply', () => {
    const clock = new HubClock();
    clock.learn({ seq: 1, result: 'ok', state: 'locked', ts: 50_000 }, 8_000);
    expect(clock.now(10_000)).toBe(52_000);
  });
});

describe('Backoff', () => {
  it('doubles up to five minutes and starts over after a reset', () => {
    let now = 0;
    const backoff = new Backoff(() => now);
    const waits = Array.from({ length: 6 }, () => {
      now += backoff.remainingMs();
      backoff.fail();
      return backoff.remainingMs();
    });
    expect(waits).toEqual([30_000, 60_000, 120_000, 240_000, 300_000, 300_000]);
    backoff.reset();
    expect(backoff.remainingMs()).toBe(0);
  });
});

describe('free period', () => {
  it('shows slashes and warns in its last 30 days', () => {
    expect(freeDisplay('2027-06-30')).toBe('2027/06/30');
    expect(freeEndingSoon('2027-06-30', at('2027-05-30'))).toBe(false);
    expect(freeEndingSoon('2027-06-30', at('2027-05-31'))).toBe(true);
    expect(freeEndingSoon('June', at('2027-05-31'))).toBe(false);
  });
});

describe('slot count', () => {
  it('counts writes per UTC day up to the limit', () => {
    expect(nextSlotCount(null, '2026-11-30')).toEqual({ day: '2026-11-30', n: 1 });
    expect(nextSlotCount({ day: '2026-11-29', n: 200 }, '2026-11-30')).toEqual({ day: '2026-11-30', n: 1 });
    expect(nextSlotCount({ day: '2026-11-30', n: 7 }, '2026-11-30')).toEqual({ day: '2026-11-30', n: 8 });
    expect(nextSlotCount({ day: '2026-11-30', n: 200 }, '2026-11-30')).toBeNull();
    expect(nextSlotCount({ day: '2026-12-01', n: 3 }, '2026-11-30')).toEqual({ day: '2026-12-01', n: 4 });
    expect(utcDay(Date.parse('2026-11-30T23:59:59Z'))).toBe('2026-11-30');
  });
});
