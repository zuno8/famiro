export type Op = 'status' | 'lock' | 'unlock';
export type DoorState = 'locked' | 'unlocked' | 'unknown';
export type Platform = 'ios' | 'android' | 'other';

export interface Envelope {
  v: number;
  home: string;
  client: string;
  dir: string;
  n: string;
  ct: string;
}

export interface Reply {
  seq: number;
  result: 'ok' | 'error';
  state: DoorState;
  error?: string;
  ts: number;
  paid?: boolean;
  until?: string;
  hub?: string;
  update?: string;
  retry?: number;
}

export const ErrorCode = {
  notSynced: 'not_synced',
  appUnavailable: 'app_unavailable',
  notConfirmed: 'not_confirmed',
  busy: 'busy',
  revoked: 'revoked',
  notPaid: 'not_paid',
  stale: 'stale',
} as const;

export const PROTOCOL_VERSION = 1;

export const Mailbox = {
  collection: 'mailbox',
  ttlMs: 5 * 60_000,
  pairing: (homeId: string) => `${homeId}_p`,
  command: (homeId: string, clientId: string) => `${homeId}_c_${clientId}`,
  reply: (homeId: string, clientId: string) => `${homeId}_r_${clientId}`,
};

export interface SlotCount {
  day: string;
  n: number;
}

export const DAILY_WRITES = 200;

export function nextSlotCount(stored: SlotCount | null, today: string): SlotCount | null {
  if (!stored || stored.day < today) return { day: today, n: 1 };
  if (stored.n >= DAILY_WRITES) return null;
  return { day: stored.day, n: stored.n + 1 };
}

export const utcDay = (ms: number): string => new Date(ms).toISOString().slice(0, 10);
