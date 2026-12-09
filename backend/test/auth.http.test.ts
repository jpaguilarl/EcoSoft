import { randomUUID, scrypt as scryptCallback } from 'node:crypto';
import { Writable } from 'node:stream';
import { decodeJwt } from 'jose';
import request from 'supertest';
import { describe, expect, it } from 'vitest';
import { createApp } from '../src/app.js';
import type { AppConfig } from '../src/config/env.js';
import { AppError } from '../src/lib/http-error.js';
import { createLogger, silentLogger } from '../src/lib/logger.js';
import type { GoogleIdTokenVerifier, GoogleProfile } from '../src/modules/auth/google.js';
import { createRateLimiter } from '../src/modules/auth/rate-limit.js';
import type {
  InsertRefreshTokenInput,
  RefreshTokenRow,
  RotateSuccessorInput,
} from '../src/modules/auth/refresh-tokens.repository.js';
import type {
  CreateGoogleUserInput,
  CreateLocalUserInput,
  UserRow,
  UserRole,
  UsersRepository,
} from '../src/modules/auth/users.repository.js';
import { buildTestConfig } from './fixtures/config.js';

// ---------------------------------------------------------------------------
// Fakes (the real router is mounted on these via createApp deps.auth)
// ---------------------------------------------------------------------------

class FakeUsersRepository implements UsersRepository {
  private readonly byId = new Map<string, UserRow>();
  private readonly idByEmail = new Map<string, string>();
  private readonly idBySub = new Map<string, string>();

  private store(row: UserRow): void {
    this.byId.set(row.id, row);
    this.idByEmail.set(row.email.toLowerCase(), row.id);
    if (row.googleSub !== null) this.idBySub.set(row.googleSub, row.id);
  }

  private replace(row: UserRow): void {
    this.byId.set(row.id, row);
  }

  /** Test helper: inserts a fully formed row. */
  add(row: Partial<UserRow> & Pick<UserRow, 'email' | 'displayName'>): UserRow {
    const full: UserRow = {
      id: row.id ?? randomUUID(),
      email: row.email,
      passwordHash: row.passwordHash ?? null,
      googleSub: row.googleSub ?? null,
      displayName: row.displayName,
      role: row.role ?? 'citizen',
      isActive: row.isActive ?? true,
      deletedAt: row.deletedAt ?? null,
      createdAt: row.createdAt ?? new Date(),
      updatedAt: row.updatedAt ?? new Date(),
    };
    this.store(full);
    return full;
  }

  /** Test helper: flips a role (e.g. municipal for authorization tests). */
  setRole(id: string, role: UserRole): void {
    const row = this.byId.get(id);
    if (row !== undefined) this.replace({ ...row, role });
  }

  /** Test helper: deactivates an account. */
  setActive(id: string, isActive: boolean): void {
    const row = this.byId.get(id);
    if (row !== undefined) this.replace({ ...row, isActive });
  }

  async findByEmail(email: string): Promise<UserRow | null> {
    const id = this.idByEmail.get(email.trim().toLowerCase());
    return id === undefined ? null : (this.byId.get(id) ?? null);
  }

  async findByGoogleSub(sub: string): Promise<UserRow | null> {
    const id = this.idBySub.get(sub);
    return id === undefined ? null : (this.byId.get(id) ?? null);
  }

  async findById(id: string): Promise<UserRow | null> {
    return this.byId.get(id) ?? null;
  }

  async createLocal(input: CreateLocalUserInput): Promise<UserRow> {
    return this.add({
      email: input.email.trim().toLowerCase(),
      passwordHash: input.passwordHash,
      displayName: input.displayName.trim(),
    });
  }

  async createGoogle(input: CreateGoogleUserInput): Promise<UserRow> {
    return this.add({
      email: input.email.trim().toLowerCase(),
      googleSub: input.sub,
      displayName: input.displayName.trim(),
      passwordHash: null,
    });
  }

  async updatePasswordHash(id: string, passwordHash: string): Promise<void> {
    const row = this.byId.get(id);
    if (row !== undefined) this.replace({ ...row, passwordHash });
  }

  async updateDisplayName(id: string, displayName: string): Promise<UserRow> {
    const row = this.byId.get(id);
    if (row === undefined) throw new Error('unknown user in fake');
    const updated: UserRow = { ...row, displayName: displayName.trim() };
    this.replace(updated);
    return updated;
  }

  async deleteAccount(id: string): Promise<boolean> {
    const row = this.byId.get(id);
    if (row === undefined) return false;
    const deleted: UserRow = {
      ...row,
      email: `deleted+${id}@deleted.invalid`,
      displayName: 'Cuenta eliminada',
      passwordHash: null,
      googleSub: null,
      isActive: false,
      deletedAt: new Date(),
    };
    this.byId.set(id, deleted);
    return true;
  }
}

class FakeRefreshTokensRepository {
  private readonly byId = new Map<string, RefreshTokenRow>();

  /** Test helper: expires every stored token. */
  expireAll(): void {
    for (const [id, row] of this.byId) {
      this.byId.set(id, { ...row, expiresAt: new Date(Date.now() - 1000) });
    }
  }

  async findByHash(tokenHash: Buffer): Promise<RefreshTokenRow | null> {
    for (const row of this.byId.values()) {
      if (row.tokenHash.equals(tokenHash)) return row;
    }
    return null;
  }

  async insert(input: InsertRefreshTokenInput): Promise<RefreshTokenRow> {
    const row: RefreshTokenRow = {
      id: randomUUID(),
      userId: input.userId,
      tokenHash: input.tokenHash,
      familyId: input.familyId,
      expiresAt: input.expiresAt,
      revokedAt: null,
      replacedBy: null,
      userAgent: input.userAgent ?? null,
      createdAt: new Date(),
    };
    this.byId.set(row.id, row);
    return row;
  }

  async revokeFamily(familyId: string): Promise<number> {
    let count = 0;
    for (const [id, row] of this.byId) {
      if (row.familyId === familyId && row.revokedAt === null) {
        this.byId.set(id, { ...row, revokedAt: new Date() });
        count += 1;
      }
    }
    return count;
  }

  async revokeAllForUser(userId: string): Promise<number> {
    let count = 0;
    for (const [id, row] of this.byId) {
      if (row.userId === userId && row.revokedAt === null) {
        this.byId.set(id, { ...row, revokedAt: new Date() });
        count += 1;
      }
    }
    return count;
  }

  async rotate(
    previous: RefreshTokenRow,
    successor: RotateSuccessorInput,
  ): Promise<RefreshTokenRow> {
    const current = this.byId.get(previous.id);
    if (current === undefined) {
      throw new AppError('INVALID_REFRESH_TOKEN', 'The refresh token is invalid.');
    }
    if (current.revokedAt !== null) {
      await this.revokeFamily(current.familyId);
      throw new AppError('TOKEN_REUSED', 'This refresh token was already used.');
    }
    const created: RefreshTokenRow = {
      id: randomUUID(),
      userId: current.userId,
      tokenHash: successor.tokenHash,
      familyId: current.familyId,
      expiresAt: successor.expiresAt,
      revokedAt: null,
      replacedBy: null,
      userAgent: successor.userAgent ?? null,
      createdAt: new Date(),
    };
    this.byId.set(created.id, created);
    this.byId.set(current.id, { ...current, revokedAt: new Date(), replacedBy: created.id });
    return created;
  }
}

interface FakeGoogleOptions {
  readonly profiles: ReadonlyMap<string, GoogleProfile>;
  readonly failures: ReadonlyMap<string, AppError>;
}

function fakeGoogleVerifier(options: FakeGoogleOptions): GoogleIdTokenVerifier {
  return {
    async verify(idToken: string): Promise<GoogleProfile> {
      const failure = options.failures.get(idToken);
      if (failure !== undefined) throw failure;
      const profile = options.profiles.get(idToken);
      if (profile === undefined) {
        throw new AppError('INVALID_GOOGLE_TOKEN', 'The Google ID token is invalid or expired.');
      }
      return profile;
    },
  };
}

const healthyCheck = async (): Promise<{ ok: boolean; latencyMs: number }> => ({
  ok: true,
  latencyMs: 1,
});

interface Harness {
  readonly app: ReturnType<typeof createApp>;
  readonly users: FakeUsersRepository;
  readonly refreshTokens: FakeRefreshTokensRepository;
  readonly rateLimiter: ReturnType<typeof createRateLimiter>;
}

function buildHarness(
  overrides: {
    config?: Partial<AppConfig>;
    users?: FakeUsersRepository;
    refreshTokens?: FakeRefreshTokensRepository;
    verifyGoogleIdToken?: GoogleIdTokenVerifier;
    rateLimiter?: ReturnType<typeof createRateLimiter>;
  } = {},
): Harness {
  const users = overrides.users ?? new FakeUsersRepository();
  const refreshTokens = overrides.refreshTokens ?? new FakeRefreshTokensRepository();
  const rateLimiter = overrides.rateLimiter ?? createRateLimiter();
  const app = createApp({
    config: buildTestConfig(overrides.config),
    logger: silentLogger(),
    checkDatabase: healthyCheck,
    checkStorage: healthyCheck,
    auth: {
      users,
      refreshTokens,
      verifyGoogleIdToken:
        overrides.verifyGoogleIdToken ??
        fakeGoogleVerifier({ profiles: new Map(), failures: new Map() }),
      rateLimiter,
    },
  });
  return { app, users, refreshTokens, rateLimiter };
}

async function registerUser(
  harness: Harness,
  overrides: { email?: string; password?: string; displayName?: string } = {},
): Promise<{ accessToken: string; refreshToken: string; userId: string }> {
  const response = await request(harness.app)
    .post('/v1/auth/register')
    .send({
      email: overrides.email ?? 'ana@example.com',
      password: overrides.password ?? 'unaClaveLarga1',
      displayName: overrides.displayName ?? 'Ana',
      firstName: 'Ana',
      lastName: 'García',
      birthDate: '2000-01-01',
      acceptedTerms: true,
      acceptedPrivacy: true,
    })
    .expect(201);
  return {
    accessToken: response.body.accessToken as string,
    refreshToken: response.body.refreshToken as string,
    userId: response.body.user.id as string,
  };
}

function captureLogs(): { lines: string[]; logger: ReturnType<typeof createLogger> } {
  const lines: string[] = [];
  const stream = new Writable({
    write(chunk: Buffer, _encoding, callback) {
      lines.push(chunk.toString());
      callback();
    },
  });
  return { lines, logger: createLogger({ nodeEnv: 'test', logLevel: 'debug' }, stream) };
}

// ---------------------------------------------------------------------------
// Logout
// ---------------------------------------------------------------------------

describe('POST /v1/auth/logout', () => {
  it('revokes the body token family and is idempotent', async () => {
    const harness = buildHarness();
    const first = await registerUser(harness);

    await request(harness.app)
      .post('/v1/auth/logout')
      .send({ refreshToken: first.refreshToken })
      .expect(204);
    // Idempotent: repeating logout is still 204.
    await request(harness.app)
      .post('/v1/auth/logout')
      .send({ refreshToken: first.refreshToken })
      .expect(204);
    // The revoked token no longer refreshes.
    const response = await request(harness.app)
      .post('/v1/auth/refresh')
      .send({ refreshToken: first.refreshToken })
      .expect(401);
    expect(response.body.code).toBe('TOKEN_REUSED');
  });

  it('with a bearer token and no body, revokes every refresh token of the user', async () => {
    const harness = buildHarness();
    const first = await registerUser(harness);
    // A second session for the same user (simulating another device).
    await request(harness.app)
      .post('/v1/auth/login')
      .send({ email: 'ana@example.com', password: 'unaClaveLarga1' })
      .expect(200);

    await request(harness.app)
      .post('/v1/auth/logout')
      .set('Authorization', `Bearer ${first.accessToken}`)
      .expect(204);

    await request(harness.app)
      .post('/v1/auth/refresh')
      .send({ refreshToken: first.refreshToken })
      .expect(401);
  });

  it('answers 401 when neither a bearer token nor a refresh token is provided', async () => {
    const harness = buildHarness();
    const response = await request(harness.app).post('/v1/auth/logout').send({}).expect(401);
    expect(response.body.code).toBe('UNAUTHORIZED');
  });

  it('still works with an expired bearer token when a refresh token is in the body', async () => {
    const harness = buildHarness();
    const first = await registerUser(harness);
    await request(harness.app)
      .post('/v1/auth/logout')
      .set('Authorization', 'Bearer not-a-valid-jwt')
      .send({ refreshToken: first.refreshToken })
      .expect(204);
  });
});

// ---------------------------------------------------------------------------
// /v1/me and /v1/admin/ping
// ---------------------------------------------------------------------------

describe('GET /v1/me', () => {
  it('answers 401 without a token', async () => {
    const harness = buildHarness();
    const response = await request(harness.app).get('/v1/me').expect(401);
    expect(response.body).toMatchObject({ code: 'UNAUTHORIZED', status: 401 });
  });

  it('answers 401 for a malformed or forged token', async () => {
    const harness = buildHarness();
    await request(harness.app)
      .get('/v1/me')
      .set('Authorization', 'Bearer forged.jwt.token')
      .expect(401);
  });

  it('returns the profile for a valid token', async () => {
    const harness = buildHarness();
    const first = await registerUser(harness, { email: 'me@example.com', displayName: 'Mee' });
    const response = await request(harness.app)
      .get('/v1/me')
      .set('Authorization', `Bearer ${first.accessToken}`)
      .expect(200);
    expect(response.body).toMatchObject({
      email: 'me@example.com',
      displayName: 'Ana García',
      role: 'citizen',
    });
    expect(response.body.createdAt).toMatch(/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}/);
    expect(response.body.accessToken).toBeUndefined();
  });
});

describe('PATCH /v1/me', () => {
  it('updates the display name', async () => {
    const harness = buildHarness();
    const first = await registerUser(harness);
    const response = await request(harness.app)
      .patch('/v1/me')
      .set('Authorization', `Bearer ${first.accessToken}`)
      .send({ displayName: 'Ana Gómez' })
      .expect(200);
    expect(response.body).toMatchObject({ displayName: 'Ana Gómez', email: 'ana@example.com' });

    const profile = await request(harness.app)
      .get('/v1/me')
      .set('Authorization', `Bearer ${first.accessToken}`)
      .expect(200);
    expect(profile.body.displayName).toBe('Ana Gómez');
  });

  it('rejects a too-short displayName with 422', async () => {
    const harness = buildHarness();
    const first = await registerUser(harness);
    const response = await request(harness.app)
      .patch('/v1/me')
      .set('Authorization', `Bearer ${first.accessToken}`)
      .send({ displayName: 'A' })
      .expect(422);
    expect(response.body.errors).toEqual(
      expect.arrayContaining([expect.objectContaining({ path: 'displayName' })]),
    );
  });

  it('rejects unknown fields with 422 (strict body)', async () => {
    const harness = buildHarness();
    const first = await registerUser(harness);
    const response = await request(harness.app)
      .patch('/v1/me')
      .set('Authorization', `Bearer ${first.accessToken}`)
      .send({ displayName: 'Valid Name', role: 'municipal' })
      .expect(422);
    expect(response.body.code).toBe('VALIDATION_ERROR');
  });
});

describe('GET /v1/admin/ping (temporary authorization probe)', () => {
  it('answers 401 without a token, 403 for citizens and 200 for municipal users', async () => {
    const harness = buildHarness();
    await request(harness.app).get('/v1/admin/ping').expect(401);

    const citizen = await registerUser(harness);
    await request(harness.app)
      .get('/v1/admin/ping')
      .set('Authorization', `Bearer ${citizen.accessToken}`)
      .expect(403);

    harness.users.setRole(citizen.userId, 'municipal');
    const response = await request(harness.app)
      .get('/v1/admin/ping')
      .set('Authorization', `Bearer ${citizen.accessToken}`)
      .expect(200);
    expect(response.body).toEqual({ ok: true });
  });
});

// ---------------------------------------------------------------------------
// Rate limiting
// ---------------------------------------------------------------------------

describe('rate limiting', () => {
  it('answers 429 with Retry-After on the 11th failed login in a minute', async () => {
    const harness = buildHarness({ rateLimiter: createRateLimiter() });
    for (let attempt = 0; attempt < 10; attempt += 1) {
      await request(harness.app)
        .post('/v1/auth/login')
        .send({ email: 'bruteforce@example.com', password: `wrong-${attempt}-pwd` })
        .expect(401);
    }

    const limited = await request(harness.app)
      .post('/v1/auth/login')
      .send({ email: 'bruteforce@example.com', password: 'another-wrong-1' })
      .expect(429);
    expect(limited.body.code).toBe('RATE_LIMITED');
    const retryAfter = Number(limited.headers['retry-after']);
    expect(Number.isInteger(retryAfter)).toBe(true);
    expect(retryAfter).toBeGreaterThanOrEqual(1);
    expect(retryAfter).toBeLessThanOrEqual(60);
  });

  it('keys by IP + email: another mailbox is not limited', async () => {
    const harness = buildHarness({ rateLimiter: createRateLimiter() });
    for (let attempt = 0; attempt < 10; attempt += 1) {
      await request(harness.app)
        .post('/v1/auth/login')
        .send({ email: 'bruteforce@example.com', password: `wrong-${attempt}-pwd` })
        .expect(401);
    }
    await request(harness.app)
      .post('/v1/auth/login')
      .send({ email: 'other@example.com', password: 'wrong-password-9' })
      .expect(401);
  });
});

// ---------------------------------------------------------------------------
// Hygiene: no stack traces, no secrets in logs
// ---------------------------------------------------------------------------

describe('response and log hygiene', () => {
  it('never includes stack traces in problem responses', async () => {
    const harness = buildHarness({ config: { googleWebClientId: '' } });
    const response = await request(harness.app)
      .post('/v1/auth/google')
      .send({ idToken: 'x' })
      .expect(500);
    const serialized = JSON.stringify(response.body);
    expect(serialized).not.toContain('stack');
    expect(serialized).not.toContain('at ');
  });

  it('never logs passwords, refresh tokens or authorization headers', async () => {
    const { lines, logger } = captureLogs();
    const users = new FakeUsersRepository();
    const refreshTokens = new FakeRefreshTokensRepository();
    const app = createApp({
      config: buildTestConfig(),
      logger,
      checkDatabase: healthyCheck,
      checkStorage: healthyCheck,
      auth: {
        users,
        refreshTokens,
        verifyGoogleIdToken: fakeGoogleVerifier({ profiles: new Map(), failures: new Map() }),
        rateLimiter: createRateLimiter(),
      },
    });

    const password = 'SuperSecret99!';
    await request(app)
      .post('/v1/auth/login')
      .send({ email: 'x@example.com', password })
      .expect(401);
    await request(app)
      .post('/v1/auth/refresh')
      .send({ refreshToken: 'raw-refresh-token-value' })
      .expect(401);
    await request(app).get('/v1/me').set('Authorization', 'Bearer forged-jwt-value').expect(401);
    await request(app)
      .post('/v1/auth/register')
      .send({
        email: 'y@example.com',
        password,
        displayName: 'Yyy',
        firstName: 'Ana',
        lastName: 'García',
        birthDate: '2000-01-01',
        acceptedTerms: true,
        acceptedPrivacy: true,
      })
      .expect(201);

    const output = lines.join('\n');
    expect(output).not.toContain(password);
    expect(output).not.toContain('raw-refresh-token-value');
    expect(output).not.toContain('forged-jwt-value');
    expect(output).not.toContain('SuperSecret99!');
  });
});

// ---------------------------------------------------------------------------
// Registration
// ---------------------------------------------------------------------------

describe('POST /v1/auth/register', () => {
  it('requires the stated minimum age and both acceptances', async () => {
    const harness = buildHarness();
    const registration = {
      email: 'age-check@example.com',
      password: 'unaClaveLarga1',
      displayName: 'Ana García',
      firstName: 'Ana',
      lastName: 'García',
      birthDate: '2099-01-01',
      acceptedTerms: true,
      acceptedPrivacy: true,
    };
    const age = await request(harness.app).post('/v1/auth/register').send(registration).expect(422);
    expect(age.body.errors).toContainEqual(expect.objectContaining({ path: 'birthDate' }));
    const terms = await request(harness.app)
      .post('/v1/auth/register')
      .send({ ...registration, birthDate: '2000-01-01', acceptedTerms: false })
      .expect(422);
    expect(terms.body.errors).toContainEqual(expect.objectContaining({ path: 'acceptedTerms' }));
  });
  it('creates a citizen account and returns the full session', async () => {
    const harness = buildHarness();
    const response = await request(harness.app)
      .post('/v1/auth/register')
      .send({
        email: 'Ana@Example.com',
        password: 'unaClaveLarga1',
        displayName: 'Ana',
        firstName: 'Ana',
        lastName: 'García',
        birthDate: '2000-01-01',
        acceptedTerms: true,
        acceptedPrivacy: true,
      })
      .expect(201);

    expect(response.body).toMatchObject({
      expiresIn: 900,
      user: { email: 'ana@example.com', displayName: 'Ana García', role: 'citizen' },
    });
    expect(typeof response.body.accessToken).toBe('string');
    expect(typeof response.body.refreshToken).toBe('string');
    expect((decodeJwt(response.body.accessToken) as { sub: string }).sub).toBe(
      response.body.user.id,
    );
    expect(response.body.refreshToken).toMatch(/^[A-Za-z0-9_-]{43}$/);

    const stored = await harness.users.findByEmail('ana@example.com');
    expect(stored?.passwordHash).toMatch(/^\$argon2id\$/);
  });

  it('answers 409 EMAIL_TAKEN for a duplicate email (case-insensitive)', async () => {
    const harness = buildHarness();
    await registerUser(harness, { email: 'ana@example.com' });
    const response = await request(harness.app)
      .post('/v1/auth/register')
      .send({
        email: 'ANA@EXAMPLE.COM',
        password: 'unaClaveLarga1',
        displayName: 'Ana Dos',
        firstName: 'Ana',
        lastName: 'García',
        birthDate: '2000-01-01',
        acceptedTerms: true,
        acceptedPrivacy: true,
      })
      .expect(409);
    expect(response.body).toMatchObject({ code: 'EMAIL_TAKEN', status: 409 });
  });

  it('answers 422 for a weak password with field errors', async () => {
    const harness = buildHarness();
    const response = await request(harness.app)
      .post('/v1/auth/register')
      .send({
        email: 'weak@example.com',
        password: 'short1',
        displayName: 'Weak',
        firstName: 'Ana',
        lastName: 'García',
        birthDate: '2000-01-01',
        acceptedTerms: true,
        acceptedPrivacy: true,
      })
      .expect(422);
    expect(response.body.code).toBe('VALIDATION_ERROR');
    expect(response.body.errors).toEqual(
      expect.arrayContaining([expect.objectContaining({ path: 'password' })]),
    );
  });

  it('answers 422 for a common password', async () => {
    const harness = buildHarness();
    const response = await request(harness.app)
      .post('/v1/auth/register')
      .send({
        email: 'common@example.com',
        password: 'Password123',
        displayName: 'Common',
        firstName: 'Ana',
        lastName: 'García',
        birthDate: '2000-01-01',
        acceptedTerms: true,
        acceptedPrivacy: true,
      })
      .expect(422);
    expect(response.body.errors).toEqual(
      expect.arrayContaining([
        expect.objectContaining({ message: expect.stringContaining('commonly used') }),
      ]),
    );
  });

  it('answers 422 when acceptedPrivacy is not true', async () => {
    const harness = buildHarness();
    const response = await request(harness.app)
      .post('/v1/auth/register')
      .send({
        email: 'noconsent@example.com',
        password: 'unaClaveLarga1',
        displayName: 'No',
        firstName: 'Ana',
        lastName: 'García',
        birthDate: '2000-01-01',
        acceptedTerms: true,
        acceptedPrivacy: false,
      })
      .expect(422);
    expect(response.body.errors).toEqual(
      expect.arrayContaining([expect.objectContaining({ path: 'acceptedPrivacy' })]),
    );
  });

  it('answers 422 for unknown fields (strict body)', async () => {
    const harness = buildHarness();
    const response = await request(harness.app)
      .post('/v1/auth/register')
      .send({
        email: 'strict@example.com',
        password: 'unaClaveLarga1',
        displayName: 'Strict',
        firstName: 'Ana',
        lastName: 'García',
        birthDate: '2000-01-01',
        acceptedTerms: true,
        acceptedPrivacy: true,
        role: 'municipal',
      })
      .expect(422);
    expect(response.body.code).toBe('VALIDATION_ERROR');
  });
});

// ---------------------------------------------------------------------------
// Login
// ---------------------------------------------------------------------------

describe('POST /v1/auth/login', () => {
  it('logs in with valid credentials and reports 900 s expiry', async () => {
    const harness = buildHarness();
    await registerUser(harness, { email: 'login@example.com' });
    const response = await request(harness.app)
      .post('/v1/auth/login')
      .send({ email: 'login@example.com', password: 'unaClaveLarga1' })
      .expect(200);
    expect(response.body).toMatchObject({
      expiresIn: 900,
      user: { email: 'login@example.com', role: 'citizen' },
    });
  });

  it('answers the same generic 401 for unknown email, wrong password and null hash', async () => {
    const harness = buildHarness();
    harness.users.add({ email: 'google-only@example.com', displayName: 'Google Only' });
    await registerUser(harness, { email: 'known@example.com' });

    for (const body of [
      { email: 'unknown@example.com', password: 'whatever-12345' },
      { email: 'known@example.com', password: 'wrong-password-1' },
      { email: 'google-only@example.com', password: 'whatever-12345' },
    ]) {
      const response = await request(harness.app).post('/v1/auth/login').send(body).expect(401);
      expect(response.body).toMatchObject({
        code: 'INVALID_CREDENTIALS',
        status: 401,
        detail: 'The email or password is incorrect.',
      });
    }
  });

  it('answers 403 ACCOUNT_DISABLED for an inactive user with the right password', async () => {
    const harness = buildHarness();
    const created = await registerUser(harness, { email: 'inactive@example.com' });
    harness.users.setActive(created.userId, false);

    const response = await request(harness.app)
      .post('/v1/auth/login')
      .send({ email: 'inactive@example.com', password: 'unaClaveLarga1' })
      .expect(403);
    expect(response.body.code).toBe('ACCOUNT_DISABLED');
  });

  it('upgrades a legacy scrypt hash to Argon2id after a successful login', async () => {
    const harness = buildHarness();
    const legacySalt = Buffer.from('0123456789abcdef');
    const legacyKey = await new Promise<Buffer>((resolve, reject) => {
      scryptCallback(
        'legacy-password-1',
        legacySalt,
        64,
        { N: 16_384, r: 8, p: 1, maxmem: 64 * 1024 * 1024 },
        (error, key) => (error !== null ? reject(error) : resolve(key)),
      );
    });
    const legacyHash = `scrypt$${legacySalt.toString('base64')}$${legacyKey.toString('base64')}`;
    const user = harness.users.add({
      email: 'legacy@example.com',
      displayName: 'Legacy',
      passwordHash: legacyHash,
    });

    await request(harness.app)
      .post('/v1/auth/login')
      .send({ email: 'legacy@example.com', password: 'legacy-password-1' })
      .expect(200);

    const stored = await harness.users.findById(user.id);
    expect(stored?.passwordHash).toMatch(/^\$argon2id\$v=19\$m=19456,t=2,p=1\$/);
  });
});

// ---------------------------------------------------------------------------
// Google
// ---------------------------------------------------------------------------

describe('GET /v1/auth/providers', () => {
  it('discloses the public web client ID without requiring a session', async () => {
    const { app } = buildHarness({ config: { googleWebClientId: 'public-web-client' } });
    const response = await request(app).get('/v1/auth/providers').expect(200);
    expect(response.body).toEqual({ googleWebClientId: 'public-web-client' });
  });
});

describe('Rewards authorization', () => {
  it('rejects access to municipal canjes by a citizen', async () => {
    const harness = buildHarness();
    const { accessToken } = await registerUser(harness);
    await request(harness.app)
      .get('/v1/municipal/rewards/redemptions')
      .set('Authorization', `Bearer ${accessToken}`)
      .expect(403);
  });
});

describe('POST /v1/auth/google', () => {
  const profiles = new Map<string, GoogleProfile>([
    [
      'good-token',
      { sub: 'sub-new', email: 'new@gmail.com', emailVerified: true, name: 'New User' },
    ],
    ['existing-token', { sub: 'sub-existing', email: 'existing@gmail.com', emailVerified: true }],
    ['link-token', { sub: 'sub-link', email: 'local@example.com', emailVerified: true }],
  ]);
  const failures = new Map<string, AppError>([
    [
      'bad-token',
      new AppError('INVALID_GOOGLE_TOKEN', 'The Google ID token is invalid or expired.'),
    ],
    [
      'unverified-token',
      new AppError('EMAIL_NOT_VERIFIED', 'The Google account email is not verified.'),
    ],
  ]);

  function buildGoogleHarness(config: Partial<AppConfig> = {}) {
    return buildHarness({
      verifyGoogleIdToken: fakeGoogleVerifier({ profiles, failures }),
      config,
    });
  }

  it('creates a new citizen with a null password hash and answers 201', async () => {
    const harness = buildGoogleHarness();
    const response = await request(harness.app)
      .post('/v1/auth/google')
      .send({ idToken: 'good-token' })
      .expect(201);

    expect(response.body).toMatchObject({
      expiresIn: 900,
      user: { email: 'new@gmail.com', displayName: 'New User', role: 'citizen' },
    });
    const stored = await harness.users.findByGoogleSub('sub-new');
    expect(stored?.passwordHash).toBeNull();
  });

  it('logs in an existing Google account with 200', async () => {
    const harness = buildGoogleHarness();
    await request(harness.app)
      .post('/v1/auth/google')
      .send({ idToken: 'existing-token' })
      .expect(201);
    const response = await request(harness.app)
      .post('/v1/auth/google')
      .send({ idToken: 'existing-token' })
      .expect(200);
    expect(response.body.user.email).toBe('existing@gmail.com');
  });

  it('answers 409 ACCOUNT_LINK_REQUIRED for a local account with the same email', async () => {
    const harness = buildGoogleHarness();
    await registerUser(harness, { email: 'local@example.com' });
    const response = await request(harness.app)
      .post('/v1/auth/google')
      .send({ idToken: 'link-token' })
      .expect(409);
    expect(response.body).toMatchObject({ code: 'ACCOUNT_LINK_REQUIRED', status: 409 });
    // Never auto-linked: no google_sub stored.
    const local = await harness.users.findByEmail('local@example.com');
    expect(local?.googleSub).toBeNull();
  });

  it('maps verifier failures to 401 problems', async () => {
    const harness = buildGoogleHarness();
    const bad = await request(harness.app)
      .post('/v1/auth/google')
      .send({ idToken: 'bad-token' })
      .expect(401);
    expect(bad.body.code).toBe('INVALID_GOOGLE_TOKEN');
    const unverified = await request(harness.app)
      .post('/v1/auth/google')
      .send({ idToken: 'unverified-token' })
      .expect(401);
    expect(unverified.body.code).toBe('EMAIL_NOT_VERIFIED');
  });

  it('answers 401 INVALID_GOOGLE_TOKEN for unknown tokens', async () => {
    const harness = buildGoogleHarness();
    const response = await request(harness.app)
      .post('/v1/auth/google')
      .send({ idToken: 'mystery-token' })
      .expect(401);
    expect(response.body.code).toBe('INVALID_GOOGLE_TOKEN');
  });

  it('answers 500 with a fixed message when Google is not configured', async () => {
    const harness = buildGoogleHarness({ googleWebClientId: '' });
    const response = await request(harness.app)
      .post('/v1/auth/google')
      .send({ idToken: 'good-token' })
      .expect(500);
    expect(response.body).toMatchObject({
      code: 'INTERNAL',
      detail: 'Google sign-in is not configured on the server',
    });
    expect(JSON.stringify(response.body)).not.toContain('stack');
  });
});

// ---------------------------------------------------------------------------
// Refresh rotation and reuse detection
// ---------------------------------------------------------------------------

describe('POST /v1/auth/refresh', () => {
  it('rotates: new pair, old token rejected afterwards', async () => {
    const harness = buildHarness();
    const first = await registerUser(harness);

    const rotated = await request(harness.app)
      .post('/v1/auth/refresh')
      .send({ refreshToken: first.refreshToken })
      .expect(200);
    expect(rotated.body).toMatchObject({ expiresIn: 900 });
    expect(rotated.body.refreshToken).not.toBe(first.refreshToken);
    expect(rotated.body.user.email).toBe('ana@example.com');

    await request(harness.app)
      .post('/v1/auth/refresh')
      .send({ refreshToken: first.refreshToken })
      .expect(401);
  });

  it('reuse revokes the whole family: the successor dies with it', async () => {
    const harness = buildHarness();
    const first = await registerUser(harness);

    const rotated = await request(harness.app)
      .post('/v1/auth/refresh')
      .send({ refreshToken: first.refreshToken })
      .expect(200);
    const secondToken = rotated.body.refreshToken as string;

    // Replay the already-rotated token → family revoked.
    const reuse = await request(harness.app)
      .post('/v1/auth/refresh')
      .send({ refreshToken: first.refreshToken })
      .expect(401);
    expect(reuse.body).toMatchObject({ code: 'TOKEN_REUSED', status: 401 });

    // The successor from the same family is now dead too.
    const successor = await request(harness.app)
      .post('/v1/auth/refresh')
      .send({ refreshToken: secondToken })
      .expect(401);
    expect(successor.body.code).toBe('TOKEN_REUSED');
  });

  it('answers SESSION_EXPIRED for an expired token', async () => {
    const harness = buildHarness();
    const first = await registerUser(harness);
    harness.refreshTokens.expireAll();

    const response = await request(harness.app)
      .post('/v1/auth/refresh')
      .send({ refreshToken: first.refreshToken })
      .expect(401);
    expect(response.body).toMatchObject({ code: 'SESSION_EXPIRED', status: 401 });
  });

  it('answers INVALID_REFRESH_TOKEN for unknown tokens', async () => {
    const harness = buildHarness();
    const response = await request(harness.app)
      .post('/v1/auth/refresh')
      .send({ refreshToken: 'A'.repeat(43) })
      .expect(401);
    expect(response.body.code).toBe('INVALID_REFRESH_TOKEN');
  });
});

// ---------------------------------------------------------------------------
// Account deletion (D9 privacy)
// ---------------------------------------------------------------------------

describe('DELETE /v1/me', () => {
  it('anonymizes the account, revokes sessions and blocks further access', async () => {
    const harness = buildHarness();
    const account = await registerUser(harness, { email: 'borrar@example.com' });

    await request(harness.app)
      .delete('/v1/me')
      .set('Authorization', `Bearer ${account.accessToken}`)
      .expect(204);

    const row = await harness.users.findById(account.userId);
    expect(row).not.toBeNull();
    expect(row?.isActive).toBe(false);
    expect(row?.deletedAt).toBeInstanceOf(Date);
    expect(row?.passwordHash).toBeNull();
    expect(row?.googleSub).toBeNull();
    expect(row?.displayName).toBe('Cuenta eliminada');
    expect(row?.email).toBe(`deleted+${account.userId}@deleted.invalid`);

    const me = await request(harness.app)
      .get('/v1/me')
      .set('Authorization', `Bearer ${account.accessToken}`)
      .expect(403);
    expect(me.body.code).toBe('ACCOUNT_DISABLED');

    await request(harness.app)
      .post('/v1/auth/refresh')
      .send({ refreshToken: account.refreshToken })
      .expect(401);

    await request(harness.app)
      .post('/v1/auth/login')
      .send({ email: 'borrar@example.com', password: 'unaClaveLarga1' })
      .expect(401);
  });

  it('requires a bearer token', async () => {
    const harness = buildHarness();
    await request(harness.app).delete('/v1/me').expect(401);
  });
});
