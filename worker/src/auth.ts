import { errors, type JWTPayload, type JWTVerifyGetKey, jwtVerify } from 'jose';
import { HttpError } from './http';

const UID = /^[A-Za-z0-9]{1,128}$/;

export type Account = { uid: string; email: string };

type FirebaseClaims = JWTPayload & {
  email?: unknown;
  email_verified?: unknown;
  firebase?: { sign_in_provider?: unknown };
};

export async function authenticate(header: string | null, projectId: string, keys: JWTVerifyGetKey): Promise<Account> {
  const token = header?.match(/^Bearer (\S+)$/)?.[1];
  if (!token) throw unauthorized();
  const claims = await verify(token, projectId, keys);
  if (!claims.sub || !UID.test(claims.sub)) throw unauthorized();
  if (claims.firebase?.sign_in_provider === 'anonymous') throw unauthorized();
  if (claims.email_verified !== true || typeof claims.email !== 'string') {
    throw new HttpError(403, { error: 'email_not_verified' });
  }
  return { uid: claims.sub, email: claims.email };
}

async function verify(token: string, projectId: string, keys: JWTVerifyGetKey): Promise<FirebaseClaims> {
  try {
    const { payload } = await jwtVerify<FirebaseClaims>(token, keys, {
      algorithms: ['RS256'],
      issuer: `https://securetoken.google.com/${projectId}`,
      audience: projectId,
    });
    return payload;
  } catch (error) {
    if (error instanceof errors.JOSEError) throw unauthorized();
    throw error;
  }
}

function unauthorized(): HttpError {
  return new HttpError(401, { error: 'unauthorized' });
}
