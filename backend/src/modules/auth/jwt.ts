import { randomUUID } from 'node:crypto';
import { SignJWT, jwtVerify, type JWTPayload } from 'jose';
import { AppError } from '../../lib/http-error.js';
import {
  ACCESS_TTL_SECONDS,
  CLOCK_TOLERANCE_SECONDS,
  JWT_AUDIENCE,
  JWT_ISSUER,
} from './auth-config.js';
import type { UserRole } from './users.repository.js';

/**
 * HS256 access tokens (D2).
 *
 * Claims: `sub` = user id, `role` = 'citizen' | 'municipal', `jti` = random
 * UUID, `iss` = 'ecosoft', `aud` = 'ecosoft-android', `iat`, `exp = iat + 900`.
 * Verification accepts up to 60 seconds of clock skew. Every verification
 * failure maps to a 401 `UNAUTHORIZED` problem with a generic detail — the
 * reason (expired vs. wrong signature vs. wrong audience) is never disclosed.
 */
export interface AccessTokenPayload {
  readonly userId: string;
  readonly role: UserRole;
  readonly jti: string;
}

export interface SignAccessTokenInput {
  readonly userId: string;
  readonly role: UserRole;
}

const GENERIC_VERIFY_DETAIL = 'Invalid or expired access token.';

export async function signAccessToken(
  input: SignAccessTokenInput,
  secret: string,
): Promise<string> {
  const issuedAt = Math.floor(Date.now() / 1000);
  return new SignJWT({ role: input.role })
    .setProtectedHeader({ alg: 'HS256' })
    .setSubject(input.userId)
    .setJti(randomUUID())
    .setIssuer(JWT_ISSUER)
    .setAudience(JWT_AUDIENCE)
    .setIssuedAt(issuedAt)
    .setExpirationTime(issuedAt + ACCESS_TTL_SECONDS)
    .sign(new TextEncoder().encode(secret));
}

export async function verifyAccessToken(
  token: string,
  secret: string,
): Promise<AccessTokenPayload> {
  let payload: JWTPayload;
  try {
    ({ payload } = await jwtVerify(token, new TextEncoder().encode(secret), {
      issuer: JWT_ISSUER,
      audience: JWT_AUDIENCE,
      clockTolerance: CLOCK_TOLERANCE_SECONDS,
      algorithms: ['HS256'],
    }));
  } catch {
    throw new AppError('UNAUTHORIZED', GENERIC_VERIFY_DETAIL);
  }

  const { sub, role, jti } = payload;
  if (
    typeof sub !== 'string' ||
    sub === '' ||
    typeof jti !== 'string' ||
    jti === '' ||
    (role !== 'citizen' && role !== 'municipal' && role !== 'admin')
  ) {
    throw new AppError('UNAUTHORIZED', GENERIC_VERIFY_DETAIL);
  }
  return { userId: sub, role, jti };
}
