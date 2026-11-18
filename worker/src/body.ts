import { badRequest } from './http';

const HOME = /^[A-Za-z0-9_-]{43}$/;
const SESSION = /^cs_[A-Za-z0-9_]+$/;
const LOCALES = ['ja', 'en'];

export type Body = Record<string, unknown>;
export type Platforms = { ios: number; android: number; other: number };

export async function readBody(request: Request): Promise<Body> {
  const body: unknown = await request.json().catch(() => undefined);
  if (typeof body !== 'object' || body === null || Array.isArray(body)) throw badRequest();
  return body as Body;
}

export function readHome(body: Body): string {
  if (typeof body.home !== 'string' || !HOME.test(body.home)) throw badRequest();
  return body.home;
}

export function readSession(body: Body): string | undefined {
  if (body.session === undefined) return undefined;
  if (typeof body.session !== 'string' || !SESSION.test(body.session)) throw badRequest();
  return body.session;
}

export function readLocale(body: Body): string {
  if (body.locale === undefined) return 'auto';
  if (typeof body.locale !== 'string' || !LOCALES.includes(body.locale)) throw badRequest();
  return body.locale;
}

export function readPlatforms(body: Body): Platforms {
  const platforms = body.platforms as Partial<Record<keyof Platforms, unknown>> | null | undefined;
  if (typeof platforms !== 'object' || platforms === null) throw badRequest();
  return { ios: count(platforms.ios), android: count(platforms.android), other: count(platforms.other) };
}

function count(value: unknown): number {
  if (typeof value !== 'number' || !Number.isInteger(value) || value < 0) throw badRequest();
  return value;
}
