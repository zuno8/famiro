export type Op = 'status' | 'lock' | 'unlock' | 'approve_reset' | 'decline_reset' | 'invite';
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

export interface Invite {
  uri: string;
  code: string;
}

export interface Reply {
  seq: number;
  result: 'ok' | 'error';
  state: DoorState;
  error?: string;
  ts: number;
  paid?: boolean;
  hub?: string;
  update?: string;
  invite?: Invite;
}

export interface ResetRequest {
  ref: string;
  code: string;
  ts: number;
}

export const ErrorCode = {
  notSynced: 'not_synced',
  appUnavailable: 'app_unavailable',
  notConfirmed: 'not_confirmed',
  busy: 'busy',
  revoked: 'revoked',
  noRequest: 'no_request',
  notPaid: 'not_paid',
  noInvite: 'no_invite',
} as const;

export const PROTOCOL_VERSION = 1;

export const Mailbox = {
  collection: 'mailbox',
  ttlMs: 5 * 60_000,
  pairing: (homeId: string) => `${homeId}_p`,
  command: (homeId: string, clientId: string) => `${homeId}_c_${clientId}`,
  reply: (homeId: string, clientId: string) => `${homeId}_r_${clientId}`,
  request: (homeId: string, clientId: string) => `${homeId}_q_${clientId}`,
};
