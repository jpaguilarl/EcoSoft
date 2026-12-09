import { SignJWT, decodeJwt } from 'jose';
import { describe, expect, it } from 'vitest';
import { AppError } from '../src/lib/http-error.js';
import {
  ACCESS_TTL_SECONDS,
  CLOCK_TOLERANCE_SECONDS,
  JWT_AUDIENCE,
  JWT_ISSUER,
} from '../src/modules/auth/auth-config.js';
import { signAccessToken, verifyAccessToken } from '../src/modules/auth/jwt.js';

const SECRET = 'test-only-jwt-secret-with-32-plus-characters';

describe('signAccessToken / verifyAccessToken', () => {
  it('roundtrips claims (sub, role, jti, iss, aud, 15-minute exp)', async () => {
    const token = await signAccessToken(
      { userId: '11111111-1111-4111-8111-111111111111', role: 'citizen' },
      SECRET,
    );
    const payload = await verifyAccessToken(token, SECRET);

    expect(payload.userId).toBe('11111111-1111-4111-8111-111111111111');
    expect(payload.role).toBe('citizen');
    expect(payload.jti).toMatch(
      /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/,
    );

    const claims = decodeJwt(token) as Record<string, unknown>;
    expect(claims.iss).toBe(JWT_ISSUER);
    expect(claims.aud).toBe(JWT_AUDIENCE);
    expect(claims.role).toBe('citizen');
    const issuedAt = claims.iat as number;
    const expiresAt = claims.exp as number;
    expect(expiresAt - issuedAt).toBe(ACCESS_TTL_SECONDS);
  });

  it('roundtrips the municipal role', async () => {
    const token = await signAccessToken({ userId: 'u-2', role: 'municipal' }, SECRET);
    expect((await verifyAccessToken(token, SECRET)).role).toBe('municipal');
  });

  it('rejects a token signed with a different secret', async () => {
    const token = await signAccessToken(
      { userId: 'u-1', role: 'citizen' },
      'another-secret-with-32-plus-characters!!',
    );
    await expect(verifyAccessToken(token, SECRET)).rejects.toMatchObject({
      code: 'UNAUTHORIZED',
      status: 401,
    });
  });

  it('rejects garbage tokens with a generic UNAUTHORIZED problem', async () => {
    await expect(verifyAccessToken('not-a-jwt', SECRET)).rejects.toSatisfy(
      (error: unknown) => error instanceof AppError && error.code === 'UNAUTHORIZED',
    );
  });
});

describe('expiry and clock tolerance', () => {
  const fixedHeader = { alg: 'HS256' };
  const baseClaims = {
    sub: 'u-1',
    role: 'citizen',
    jti: 'j-1',
    iss: JWT_ISSUER,
    aud: JWT_AUDIENCE,
  };

  function signWithExp(secondsAgo: number): Promise<string> {
    const now = Math.floor(Date.now() / 1000);
    return new SignJWT({ ...baseClaims })
      .setProtectedHeader(fixedHeader)
      .setIssuedAt(now - 3600)
      .setExpirationTime(now - secondsAgo)
      .sign(new TextEncoder().encode(SECRET));
  }

  it(`accepts a token expired less than ${CLOCK_TOLERANCE_SECONDS}s ago (tolerance)`, async () => {
    const token = await signWithExp(30);
    const payload = await verifyAccessToken(token, SECRET);
    expect(payload.userId).toBe('u-1');
  });

  it('rejects a token expired beyond the tolerance', async () => {
    const token = await signWithExp(CLOCK_TOLERANCE_SECONDS + 60);
    await expect(verifyAccessToken(token, SECRET)).rejects.toMatchObject({
      code: 'UNAUTHORIZED',
    });
  });
});

describe('issuer and audience enforcement', () => {
  function signWith(claims: Record<string, unknown>): Promise<string> {
    const now = Math.floor(Date.now() / 1000);
    return new SignJWT(claims)
      .setProtectedHeader({ alg: 'HS256' })
      .setIssuedAt(now)
      .setExpirationTime(now + 300)
      .sign(new TextEncoder().encode(SECRET));
  }

  it('rejects a wrong audience', async () => {
    const token = await signWith({
      sub: 'u-1',
      role: 'citizen',
      jti: 'j-1',
      iss: JWT_ISSUER,
      aud: 'wrong-audience',
    });
    await expect(verifyAccessToken(token, SECRET)).rejects.toMatchObject({
      code: 'UNAUTHORIZED',
    });
  });

  it('rejects a wrong issuer', async () => {
    const token = await signWith({
      sub: 'u-1',
      role: 'citizen',
      jti: 'j-1',
      iss: 'other-issuer',
      aud: JWT_AUDIENCE,
    });
    await expect(verifyAccessToken(token, SECRET)).rejects.toMatchObject({
      code: 'UNAUTHORIZED',
    });
  });

  it('rejects a payload with an unexpected role value', async () => {
    const token = await signWith({
      sub: 'u-1',
      role: 'unknown',
      jti: 'j-1',
      iss: JWT_ISSUER,
      aud: JWT_AUDIENCE,
    });
    await expect(verifyAccessToken(token, SECRET)).rejects.toMatchObject({
      code: 'UNAUTHORIZED',
    });
  });
});
