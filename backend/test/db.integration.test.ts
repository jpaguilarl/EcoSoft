import { randomBytes, randomUUID } from 'node:crypto';
import sharp from 'sharp';
import request from 'supertest';
import { afterAll, beforeAll, describe, expect, it, vi } from 'vitest';
import { createApp } from '../src/app.js';
import { loadConfig, type AppConfig } from '../src/config/env.js';
import { runMigrations } from '../src/db/migrate.js';
import { closePool, query } from '../src/db/pool.js';
import { recomputeActiveReports } from '../src/db/recompute.js';
import { resetDatabase } from '../src/db/reset.js';
import { ensureBucket } from '../src/db/s3.js';
import { seedDatabase } from '../src/db/seed.js';
import { silentLogger } from '../src/lib/logger.js';
import { signAccessToken } from '../src/modules/auth/jwt.js';
import { verifyPassword } from '../src/modules/auth/password.js';
import { PgRefreshTokensRepository } from '../src/modules/auth/refresh-tokens.repository.js';
import { generateRefreshToken } from '../src/modules/auth/tokens.js';
import { PgUsersRepository } from '../src/modules/auth/users.repository.js';
import { runPriorityJobsTick } from '../src/modules/priority/priority.jobs.js';
import { readImageMetadata } from '../src/modules/reports/image.service.js';
import { createStorageService } from '../src/modules/reports/storage.service.js';
import type { FcmSender } from '../src/modules/notifications/fcm.sender.js';
import { runNotificationJobsTick } from '../src/modules/notifications/notifications.jobs.js';

/**
 * Integration tests are skipped by default. They need a disposable PostgreSQL
 * instance with PostGIS and DESTROY the configured database (reset + migrate).
 *
 * Run with:
 *   RUN_DB_TESTS=1 DATABASE_URL=postgresql://ecosoft:ecosoft@localhost:5432/ecosoft npm test
 */
const describeDb = process.env.RUN_DB_TESTS === '1' ? describe : describe.skip;

describeDb('database migrations and seed (integration)', () => {
  const citizenPassword = 'SeedFixture-Citizen-17!';
  const municipalPassword = 'SeedFixture-Municipal-83!';

  beforeAll(async () => {
    vi.stubEnv('DEMO_CITIZEN_PASSWORD', citizenPassword);
    vi.stubEnv('DEMO_MUNICIPAL_PASSWORD', municipalPassword);
    await resetDatabase();
  }, 120_000);

  afterAll(async () => {
    vi.unstubAllEnvs();
    await closePool();
  });

  it('records migrations with checksums and installs the required extensions', async () => {
    const migrations = await query<{ version: string; checksum: string; applied_at: Date }>(
      'SELECT version, checksum, applied_at FROM schema_migrations ORDER BY version',
    );

    expect(migrations.rows.map((row) => row.version)).toEqual([
      '001_extensions.sql',
      '002_initial_schema.sql',
      '003_refresh_tokens.sql',
      '004_reporting_schema.sql',
      '005_zones_priority_jobs.sql',
      '006_account_deletion.sql',
      '007_notifications.sql',
      '008_rewards.sql',
      '009_account_recovery.sql',
      '010_reward_product_images.sql',
      '011_clarify_electronics_guidance.sql',
      '012_report_media.sql',
      '013_recycling_points.sql',
      '014_exposure_geometries.sql',
      '014_hazard_notifications.sql',
      '015_recompute_health_priorities.sql',
      '016_san_marcos_pilot_zones.sql',
      '017_report_category_history.sql',
      '018_lima_oeste_zones.sql',
      '019_published_recycling_points.sql',
      '020_municipal_districts.sql',
      '021_waste_catalog_expansion.sql',
      '022_sensitive_zones_lima_central.sql',
      '023_sensitive_zones_lima_districts.sql',
      '024_deduplicate_hazard_alerts.sql',
      '025_lima_metropolitana_sensitive_zones.sql',
    ]);
    for (const row of migrations.rows) {
      expect(row.checksum).toMatch(/^[0-9a-f]{64}$/);
      expect(row.applied_at).toBeInstanceOf(Date);
    }

    const extensions = await query<{ extname: string }>(
      "SELECT extname FROM pg_extension WHERE extname IN ('postgis', 'pgcrypto', 'citext') ORDER BY extname",
    );
    expect(extensions.rows.map((row) => row.extname)).toEqual(['citext', 'pgcrypto', 'postgis']);
  });

  it('is idempotent for migrate and seed', async () => {
    const applied = await runMigrations();
    expect(applied).toEqual([]);

    await seedDatabase();
    await seedDatabase();

    const streams = await query<{ count: number }>(
      'SELECT count(*)::int AS count FROM waste_streams',
    );
    const categories = await query<{ count: number }>(
      'SELECT count(*)::int AS count FROM categories',
    );
    const users = await query<{ count: number }>('SELECT count(*)::int AS count FROM users');
    const zones = await query<{ count: number }>(
      "SELECT count(*)::int AS count FROM sensitive_zones WHERE source_ref LIKE 'osm:%'",
    );
    const recyclingPoints = await query<{ count: number }>(
      'SELECT count(*)::int AS count FROM recycling_points WHERE source_url IS NOT NULL',
    );
    const reports = await query<{ count: number }>('SELECT count(*)::int AS count FROM reports');

    expect(streams.rows[0]?.count).toBe(5);
    expect(categories.rows[0]?.count).toBe(19);
    expect(users.rows[0]?.count).toBe(2);
    expect(zones.rows[0]?.count).toBeGreaterThan(300);
    expect(recyclingPoints.rows[0]?.count).toBe(4);
    expect(reports.rows[0]?.count).toBe(12);

    const catalog = await query<{
      slug: string;
      type_weight: number;
      stream: string;
      icon_key: string;
      default_severity: number;
    }>(
      `SELECT slug, type_weight, stream::text AS stream, icon_key, default_severity
       FROM categories ORDER BY id`,
    );
    expect(catalog.rows.map((row) => row.slug)).toEqual([
      'peligrosos',
      'electronicos',
      'escombros',
      'voluminosos',
      'sanitarios',
      'organicos',
      'mixtos',
      'plasticos',
      'vidrio',
      'metales',
      'textiles_madera',
      'papel',
      'pilas-baterias',
      'quimicos',
      'cortopunzantes',
      'poda',
      'textiles',
      'neumaticos',
      'tecnopor',
    ]);
    expect(catalog.rows[0]).toMatchObject({
      type_weight: 100,
      stream: 'peligroso',
      icon_key: 'warning',
      default_severity: 3,
    });
    expect(catalog.rows[11]).toMatchObject({ type_weight: 20, stream: 'aprovechable' });
  });

  it('scopes municipal data entry to the assigned district', async () => {
    const config = loadConfig();
    const app = createApp({ config, logger: silentLogger() });
    const accounts = new PgUsersRepository();
    const worker = await accounts.findByEmail('entidad@ecosoft.local');
    const citizen = await accounts.findByEmail('test@ecosoft.local');
    if (!worker || !citizen) throw new Error('Missing demo accounts');
    const token = await signAccessToken({ userId: worker.id, role: 'municipal' }, config.jwtSecret);
    const citizenToken = await signAccessToken(
      { userId: citizen.id, role: 'citizen' },
      config.jwtSecret,
    );
    const admin = { Authorization: 'Bearer ' + token };
    await request(app)
      .get('/v1/municipal-districts')
      .set('Authorization', 'Bearer ' + citizenToken)
      .expect(403);
    const all = await request(app).get('/v1/municipal-districts').set(admin).expect(200);
    expect(all.body).toHaveLength(13);

    await query('UPDATE users SET municipal_district_code = $2 WHERE id = $1', [
      worker.id,
      '150101',
    ]);
    try {
      const scoped = await request(app).get('/v1/municipal-districts').set(admin).expect(200);
      expect(scoped.body).toHaveLength(1);
      const { latitude, longitude } = scoped.body[0] as { latitude: number; longitude: number };
      const other = all.body.find((d: { code: string }) => d.code === '150122');
      const location = { latitude, longitude };
      const outside = { latitude: other.latitude, longitude: other.longitude };
      const zone = { name: 'Escuela de prueba territorial', type: 'colegio', radiusM: 30 };
      const point = {
        name: 'Centro de prueba territorial',
        type: 'centro_acopio',
        acceptedCategoryIds: [12],
      };
      await request(app)
        .post('/v1/zones')
        .set(admin)
        .send({ ...zone, center: outside })
        .expect(403);
      const addedZone = await request(app)
        .post('/v1/zones')
        .set(admin)
        .send({ ...zone, center: location })
        .expect(201);
      await request(app)
        .patch('/v1/zones/' + addedZone.body.id)
        .set(admin)
        .send({ center: outside })
        .expect(403);
      await request(app)
        .post('/v1/recycling-points')
        .set(admin)
        .send({ ...point, location: outside })
        .expect(403);
      const addedPoint = await request(app)
        .post('/v1/recycling-points')
        .set(admin)
        .send({ ...point, location })
        .expect(201);
      await request(app)
        .patch('/v1/recycling-points/' + addedPoint.body.id)
        .set(admin)
        .send({ location: outside })
        .expect(403);
      const points = await request(app)
        .get('/v1/recycling-points?district=150101')
        .set(admin)
        .expect(200);
      expect(points.body).toContainEqual(expect.objectContaining({ id: addedPoint.body.id }));
      await request(app)
        .delete('/v1/zones/' + addedZone.body.id)
        .set(admin)
        .expect(200);
      await request(app)
        .delete('/v1/recycling-points/' + addedPoint.body.id)
        .set(admin)
        .expect(200);
    } finally {
      await query('UPDATE users SET municipal_district_code = NULL WHERE id = $1', [worker.id]);
    }
  });

  it('stores Argon2id password hashes and the seeded roles', async () => {
    const users = await query<{ email: string; password_hash: string; role: string }>(
      'SELECT email, password_hash, role FROM users ORDER BY email',
    );

    expect(users.rows).toEqual([
      expect.objectContaining({ email: 'entidad@ecosoft.local', role: 'municipal' }),
      expect.objectContaining({ email: 'test@ecosoft.local', role: 'citizen' }),
    ]);
    for (const user of users.rows) {
      expect(user.password_hash).toMatch(/^\$argon2id\$v=19\$m=19456,t=2,p=1\$/);
      const password = user.role === 'municipal' ? municipalPassword : citizenPassword;
      expect((await verifyPassword(user.password_hash, password)).valid).toBe(true);
    }
  });

  it('applies 003: is_active default, refresh_tokens columns and indexes', async () => {
    const column = await query<{ column_default: string; is_nullable: string }>(
      `SELECT column_default, is_nullable FROM information_schema.columns
       WHERE table_name = 'users' AND column_name = 'is_active'`,
    );
    expect(column.rows[0]?.is_nullable).toBe('NO');

    const indexes = await query<{ indexname: string; indisunique: boolean }>(
      `SELECT i.relname AS indexname, ix.indisunique
       FROM pg_index ix
       JOIN pg_class i ON i.oid = ix.indexrelid
       JOIN pg_class t ON t.oid = ix.indrelid
       WHERE t.relname = 'refresh_tokens'`,
    );
    const names = indexes.rows.map((row) => row.indexname);
    expect(names).toContain('refresh_tokens_token_hash_uq');
    expect(names).toContain('refresh_tokens_user_expires_idx');
    expect(names).toContain('refresh_tokens_family_idx');
    expect(
      indexes.rows.find((row) => row.indexname === 'refresh_tokens_token_hash_uq')?.indisunique,
    ).toBe(true);
  });
});

describeDb('auth repositories against the real database (integration)', () => {
  beforeAll(async () => {
    await resetDatabase();
  }, 120_000);

  afterAll(async () => {
    await closePool();
  });

  it('creates users, looks emails up case-insensitively and defaults to active citizens', async () => {
    const users = new PgUsersRepository();

    const created = await users.createLocal({
      email: 'Ana@Example.com',
      passwordHash: '$argon2id$v=19$m=19456,t=2,p=1$test$hash',
      displayName: 'Ana',
    });
    expect(created.role).toBe('citizen');
    expect(created.isActive).toBe(true);
    expect(created.googleSub).toBeNull();

    // citext: lookup succeeds with a different case; input is trimmed.
    expect((await users.findByEmail('  ana@example.com '))?.id).toBe(created.id);
    expect(await users.findByEmail('nobody@example.com')).toBeNull();
    // citext compares case-insensitively but preserves the stored spelling.
    expect((await users.findById(created.id))?.email).toBe('Ana@Example.com');

    const google = await users.createGoogle({
      sub: 'google-sub-int',
      email: 'goo@Example.com',
      displayName: 'Goo',
    });
    expect(google.passwordHash).toBeNull();
    expect((await users.findByGoogleSub('google-sub-int'))?.id).toBe(google.id);

    await users.updatePasswordHash(created.id, '$argon2id$v=19$m=19456,t=2,p=1$test$hash2');
    expect((await users.findById(created.id))?.passwordHash).toBe(
      '$argon2id$v=19$m=19456,t=2,p=1$test$hash2',
    );

    const renamed = await users.updateDisplayName(created.id, 'Ana Gómez');
    expect(renamed.displayName).toBe('Ana Gómez');
  });

  it('rotates refresh tokens in a family and revokes it on demand', async () => {
    const users = new PgUsersRepository();
    const tokens = new PgRefreshTokensRepository();
    const user = await users.createLocal({
      email: 'rotate@example.com',
      passwordHash: '$argon2id$v=19$m=19456,t=2,p=1$test$hash',
      displayName: 'Rotate',
    });

    const first = generateRefreshToken();
    const inserted = await tokens.insert({
      userId: user.id,
      tokenHash: first.hash,
      familyId: randomUUID(),
      expiresAt: new Date(Date.now() + 86_400_000),
      userAgent: 'vitest',
    });
    expect(inserted.revokedAt).toBeNull();
    expect((await tokens.findByHash(first.hash))?.id).toBe(inserted.id);

    const second = generateRefreshToken();
    const rotated = await tokens.rotate(inserted, {
      tokenHash: second.hash,
      expiresAt: new Date(Date.now() + 86_400_000),
      userAgent: 'vitest-2',
    });
    expect(rotated.familyId).toBe(inserted.familyId);
    expect(rotated.revokedAt).toBeNull();

    const previousRow = await tokens.findByHash(first.hash);
    expect(previousRow?.revokedAt).not.toBeNull();
    expect(previousRow?.replacedBy).toBe(rotated.id);

    // The whole family dies with revokeFamily.
    const revoked = await tokens.revokeFamily(inserted.familyId);
    expect(revoked).toBe(1);
    expect((await tokens.findByHash(second.hash))?.revokedAt).not.toBeNull();

    await tokens.revokeAllForUser(user.id);
    const remaining = await query<{ count: number }>(
      'SELECT count(*)::int AS count FROM refresh_tokens WHERE user_id = $1 AND revoked_at IS NULL',
      [user.id],
    );
    expect(remaining.rows[0]?.count).toBe(0);
  });
});

// ---------------------------------------------------------------------------
// D3: reports, media, priority, clusters and zones against real PostGIS/MinIO
// ---------------------------------------------------------------------------

describeDb('D3 reports, media, priority and zones (integration)', () => {
  const FAR = { latitude: 4.62, longitude: -74.22 };
  let app: ReturnType<typeof createApp>;
  let config: AppConfig;
  let storage: ReturnType<typeof createStorageService>;
  let citizenId: string;
  let municipalId: string;
  let otherCitizenId: string;
  let citizenToken: string;
  let municipalToken: string;
  let otherCitizenToken: string;
  let adminToken: string;
  let uploadedKey: string;
  let reportId: string;

  async function makeJpeg(width = 2000, height = 1500): Promise<Buffer> {
    const raw = randomBytes(width * height * 3);
    const base = await sharp(raw, { raw: { width, height, channels: 3 } })
      .jpeg({ quality: 92 })
      .toBuffer();
    return sharp(base)
      .withMetadata({ orientation: 6, exif: { IFD0: { Make: 'EcoSoftTest' } } })
      .jpeg({ quality: 92 })
      .toBuffer();
  }

  async function putImage(userId: string, buffer: Buffer, extension = 'jpg'): Promise<string> {
    const key = `reports/${userId}/${randomUUID()}.${extension}`;
    await storage.put(key, buffer, 'image/jpeg');
    return key;
  }

  function body(overrides: Record<string, unknown> = {}): Record<string, unknown> {
    return {
      clientUuid: randomUUID(),
      categoryId: 1,
      imageKey: uploadedKey,
      latitude: FAR.latitude,
      longitude: FAR.longitude,
      accuracyM: 6.5,
      capturedAt: new Date(Date.now() - 3_600_000).toISOString(),
      severity: 3,
      notes: 'Integración D3.',
      aiLabels: [{ text: 'Debris', confidence: 0.88 }],
      aiSuggested: true,
      ...overrides,
    };
  }

  async function tokenFor(userId: string, role: 'citizen' | 'municipal'): Promise<string> {
    return signAccessToken({ userId, role }, config.jwtSecret);
  }

  beforeAll(async () => {
    await resetDatabase();
    config = loadConfig();
    await ensureBucket();
    storage = createStorageService();

    const users = await query<{ id: string; email: string }>(
      `SELECT id, email FROM users WHERE email IN ('test@ecosoft.local', 'entidad@ecosoft.local')`,
    );
    const citizen = users.rows.find((row) => row.email === 'test@ecosoft.local');
    const municipal = users.rows.find((row) => row.email === 'entidad@ecosoft.local');
    if (citizen === undefined || municipal === undefined) throw new Error('seed users missing');
    citizenId = citizen.id;
    municipalId = municipal.id;

    const other = await new PgUsersRepository().createLocal({
      email: `other-${randomUUID()}@ecosoft.local`,
      passwordHash: '$argon2id$v=19$m=19456,t=2,p=1$test$hash',
      displayName: 'Otro Ciudadano',
    });
    otherCitizenId = other.id;

    citizenToken = await tokenFor(citizenId, 'citizen');
    municipalToken = await tokenFor(municipalId, 'municipal');
    otherCitizenToken = await tokenFor(otherCitizenId, 'citizen');
    const admin = await query<{ id: string }>(`INSERT INTO users (email, display_name, role)
      VALUES ('admin-test@ecosoft.local', 'Admin de prueba', 'admin') RETURNING id`);
    adminToken = await signAccessToken(
      { userId: admin.rows[0]!.id, role: 'admin' },
      config.jwtSecret,
    );

    app = createApp({
      config,
      logger: silentLogger(),
      checkDatabase: async () => ({ ok: true, latencyMs: 1 }),
      checkStorage: async () => ({ ok: true, latencyMs: 1 }),
    });
  }, 180_000);

  afterAll(async () => {
    await closePool();
  });

  it('creates a report with a real image and sanitizes it (no EXIF, resized, thumb)', async () => {
    const original = await makeJpeg();
    const metaBefore = await readImageMetadata(original);
    expect(metaBefore.exif).toBeDefined();
    uploadedKey = await putImage(citizenId, original);

    const response = await request(app)
      .post('/v1/reports')
      .set('Authorization', `Bearer ${citizenToken}`)
      .send(body())
      .expect(201);

    reportId = response.body.id as string;
    expect(response.body.category.stream).toMatchObject({ code: 'peligroso' });
    expect(response.body.priority).toMatchObject({
      score: 65,
      level: 'media',
      appliedFloor: false,
    });
    expect(response.body.priority.breakdown).toMatchObject({
      configVersion: 4,
      type: { categorySlug: 'peligrosos', stream: 'peligroso', value: 100, weight: 0.6 },
      severity: { value: 3, score: 100, weight: 0.05 },
      frequency: { activeReports: 1, score: 0, weight: 0.15 },
    });

    const sanitized = await storage.getBuffer(uploadedKey);
    const metaAfter = await readImageMetadata(sanitized);
    expect(metaAfter.exif).toBeUndefined();
    expect(metaAfter.width).toBeLessThanOrEqual(1600);
    expect(metaAfter.height).toBeLessThanOrEqual(1600);
    expect(sanitized.byteLength).toBeLessThan(original.byteLength);

    const thumbKey = uploadedKey.replace(/\.jpg$/, '_thumb.jpg');
    const thumb = await storage.head(thumbKey);
    expect(thumb).not.toBeNull();
    expect(thumb?.contentType).toBe('image/jpeg');

    const row = await query<{
      image_width: number;
      image_height: number;
      image_bytes: number;
      priority_score: string;
      priority_breakdown: { configVersion: number };
    }>(
      `SELECT image_width, image_height, image_bytes, priority_score::text, priority_breakdown
       FROM reports WHERE id = $1`,
      [reportId],
    );
    expect(row.rows[0]?.image_width).toBe(metaAfter.width);
    expect(row.rows[0]?.image_height).toBe(metaAfter.height);
    expect(row.rows[0]?.image_bytes).toBe(sanitized.byteLength);
    expect(row.rows[0]?.priority_breakdown.configVersion).toBe(4);

    const history = await query<{ from_status: string | null; to_status: string }>(
      'SELECT from_status, to_status FROM report_status_history WHERE report_id = $1',
      [reportId],
    );
    expect(history.rows).toEqual([{ from_status: null, to_status: 'pendiente' }]);

    // The authenticated proxy serves the image; anonymous access does not.
    const media = await request(app)
      .get(`/v1/media/${uploadedKey}`)
      .set('Authorization', `Bearer ${citizenToken}`)
      .expect(200);
    expect(media.headers['content-type']).toContain('image/jpeg');
    expect(media.headers['cache-control']).toBe('private, max-age=86400');
    await request(app).get(`/v1/media/${uploadedKey}`).expect(401);
  }, 60_000);

  it('is idempotent for the same clientUuid: same report, one history row, untouched image', async () => {
    const sizeBefore = (await storage.head(uploadedKey))?.size;
    const replayBody = body({ clientUuid: '11111111-1111-4111-8111-aaaaaaaaaaaa' });
    const first = await request(app)
      .post('/v1/reports')
      .set('Authorization', `Bearer ${citizenToken}`)
      .send(replayBody)
      .expect(201);
    const sizeAfterFirst = (await storage.head(uploadedKey))?.size;

    const second = await request(app)
      .post('/v1/reports')
      .set('Authorization', `Bearer ${citizenToken}`)
      .send(replayBody)
      .expect(200);
    const sizeAfterSecond = (await storage.head(uploadedKey))?.size;

    expect(second.body.id).toBe(first.body.id);
    expect(sizeAfterFirst).toBe(sizeAfterSecond);
    const history = await query<{ count: number }>(
      'SELECT count(*)::int AS count FROM report_status_history WHERE report_id = $1',
      [first.body.id],
    );
    expect(history.rows[0]?.count).toBe(1);
    // The replay did not create an extra report either.
    const count = await query<{ count: number }>(
      'SELECT count(*)::int AS count FROM reports WHERE client_uuid = $1',
      ['11111111-1111-4111-8111-aaaaaaaaaaaa'],
    );
    expect(count.rows[0]?.count).toBe(1);
    expect(sizeBefore).toBeGreaterThan(0);
  }, 60_000);

  it('rejects a missing image, another user key, fake MIME and an oversized upload', async () => {
    const missing = await request(app)
      .post('/v1/reports')
      .set('Authorization', `Bearer ${citizenToken}`)
      .send(body({ imageKey: `reports/${citizenId}/${randomUUID()}.jpg` }))
      .expect(404);
    expect(missing.body.code).toBe('IMAGE_NOT_FOUND');

    const otherImage = await putImage(otherCitizenId, await makeJpeg(400, 300));
    const foreign = await request(app)
      .post('/v1/reports')
      .set('Authorization', `Bearer ${citizenToken}`)
      .send(body({ imageKey: otherImage }))
      .expect(403);
    expect(foreign.body.code).toBe('FORBIDDEN');

    const fakeKey = await putImage(citizenId, Buffer.from('this is not an image'));
    const fake = await request(app)
      .post('/v1/reports')
      .set('Authorization', `Bearer ${citizenToken}`)
      .send(body({ imageKey: fakeKey }))
      .expect(422);
    expect(fake.body.code).toBe('INVALID_IMAGE');

    const hugeKey = await putImage(citizenId, Buffer.alloc(8 * 1024 * 1024 + 1));
    const huge = await request(app)
      .post('/v1/reports')
      .set('Authorization', `Bearer ${citizenToken}`)
      .send(body({ imageKey: hugeKey }))
      .expect(413);
    expect(huge.body.code).toBe('UPLOAD_TOO_LARGE');
  }, 90_000);

  it('corrects only the owner’s pending report and records the recomputed priority once', async () => {
    const key = await putImage(citizenId, await makeJpeg(400, 300));
    const before = await request(app)
      .post('/v1/reports')
      .set('Authorization', `Bearer ${citizenToken}`)
      .send(
        body({ categoryId: 12, imageKey: key, latitude: -12.056, longitude: -77.085, severity: 1 }),
      )
      .expect(201);
    const id = before.body.id as string;
    const endpoint = `/v1/reports/${id}/category`;
    const input = { categoryId: 1, expectedCategoryId: 12 };
    await request(app)
      .patch(endpoint)
      .set('Authorization', `Bearer ${otherCitizenToken}`)
      .send(input)
      .expect(403);
    await request(app)
      .patch(endpoint)
      .set('Authorization', `Bearer ${municipalToken}`)
      .send(input)
      .expect(403);
    const corrected = await request(app)
      .patch(endpoint)
      .set('Authorization', `Bearer ${citizenToken}`)
      .send(input)
      .expect(200);
    expect(corrected.body).toMatchObject({
      category: { id: 1 },
      status: 'pendiente',
      canEditCategory: true,
      aiSuggested: false,
      priority: { level: 'alta', score: 78 },
    });
    expect(corrected.body.statusHistory).toHaveLength(2);
    const history = await request(app)
      .get(`/v1/reports/${id}/history`)
      .set('Authorization', `Bearer ${municipalToken}`)
      .expect(200);
    expect(history.body[1].categoryChange).toMatchObject({
      previousCategory: { id: 12 },
      newCategory: { id: 1 },
      newPriorityScore: 78,
    });
    const retry = await request(app)
      .patch(endpoint)
      .set('Authorization', `Bearer ${citizenToken}`)
      .send(input)
      .expect(200);
    expect(retry.body.statusHistory).toHaveLength(2);
    await request(app)
      .patch(endpoint)
      .set('Authorization', `Bearer ${citizenToken}`)
      .send({ categoryId: 8, expectedCategoryId: 12 })
      .expect(409);
    await request(app)
      .patch(`/v1/reports/${id}/status`)
      .set('Authorization', `Bearer ${municipalToken}`)
      .send({ status: 'en_atencion' })
      .expect(200);
    await request(app)
      .patch(endpoint)
      .set('Authorization', `Bearer ${citizenToken}`)
      .send({ categoryId: 12, expectedCategoryId: 1 })
      .expect(409);
  });

  it('lists published recycling stations near San Marcos for a guest', async () => {
    const result = await request(app)
      .get('/v1/recycling-points/published?bbox=-77.106,-12.077,-77.066,-12.040')
      .expect(200);
    expect(result.body).toHaveLength(4);
    expect(result.body).toContainEqual(
      expect.objectContaining({
        name: expect.stringContaining('Promart'),
        acceptedCategoryIds: expect.arrayContaining([8, 12]),
        sourceUrl: expect.stringContaining('reciclaconsciente.pe'),
      }),
    );
    expect(result.body).not.toContainEqual(
      expect.objectContaining({ createdBy: expect.anything() }),
    );
  });

  it('clusters nearby reports and keeps resolved reports in historical recurrence', async () => {
    const at = { latitude: 4.6, longitude: -74.2 };
    const image = await putImage(citizenId, await makeJpeg(600, 400));
    const created: { id: string; score: number }[] = [];
    for (let index = 0; index < 3; index += 1) {
      const response = await request(app)
        .post('/v1/reports')
        .set('Authorization', `Bearer ${citizenToken}`)
        .send(
          body({
            imageKey: image,
            clientUuid: randomUUID(),
            latitude: at.latitude + index * 0.00005,
            longitude: at.longitude,
            severity: 3,
          }),
        )
        .expect(201);
      created.push({
        id: response.body.id as string,
        score: response.body.priority.score as number,
      });
    }
    expect(created[2]?.score).toBeCloseTo(71, 2);

    const clusters = await query<{ id: string; cluster_id: string }>(
      `SELECT id, cluster_id FROM reports WHERE id = ANY($1::uuid[])`,
      [created.map((report) => report.id)],
    );
    expect(new Set(clusters.rows.map((row) => row.cluster_id)).size).toBe(1);

    const far = await request(app)
      .post('/v1/reports')
      .set('Authorization', `Bearer ${citizenToken}`)
      .send(
        body({
          imageKey: image,
          clientUuid: randomUUID(),
          latitude: at.latitude + 0.0009,
          longitude: at.longitude,
          severity: 3,
        }),
      )
      .expect(201);
    const farRow = await query<{ cluster_id: string }>(
      'SELECT cluster_id FROM reports WHERE id = $1',
      [far.body.id],
    );
    expect(farRow.rows[0]?.cluster_id).not.toBe(clusters.rows[0]?.cluster_id);

    // pendiente → en_atencion does not remove it from the active count.
    await request(app)
      .patch(`/v1/reports/${created[0]?.id}/status`)
      .set('Authorization', `Bearer ${municipalToken}`)
      .send({ status: 'en_atencion', expectedStatus: 'pendiente', note: 'Brigada.' })
      .expect(200);
    const stillActive = await request(app)
      .get(`/v1/reports/${created[2]?.id}`)
      .set('Authorization', `Bearer ${municipalToken}`)
      .expect(200);
    expect(stillActive.body.priority.breakdown.frequency.activeReports).toBe(3);

    // A resolved report still records a recent accumulation at that location.
    await request(app)
      .patch(`/v1/reports/${created[0]?.id}/status`)
      .set('Authorization', `Bearer ${municipalToken}`)
      .send({ status: 'resuelto', expectedStatus: 'en_atencion', note: 'Resuelto.' })
      .expect(200);

    const afterResolution = await request(app)
      .get(`/v1/reports/${created[2]?.id}`)
      .set('Authorization', `Bearer ${municipalToken}`)
      .expect(200);
    expect(afterResolution.body.priority.breakdown.frequency.activeReports).toBe(3);
    expect(afterResolution.body.priority.score).toBeCloseTo(71, 2);
  }, 90_000);

  it('raises priority with a zone at 100 m after the worker tick, ignores 600 m and lowers on delete', async () => {
    const base = { latitude: 4.5, longitude: -74.3 };
    const image = await putImage(citizenId, await makeJpeg(600, 400));
    const created = await request(app)
      .post('/v1/reports')
      .set('Authorization', `Bearer ${citizenToken}`)
      .send(
        body({
          imageKey: image,
          clientUuid: randomUUID(),
          categoryId: 12,
          severity: 1,
          latitude: base.latitude,
          longitude: base.longitude,
        }),
      )
      .expect(201);
    expect(created.body.priority.score).toBe(12);

    const zone = await request(app)
      .post('/v1/zones')
      .set('Authorization', `Bearer ${adminToken}`)
      .send({
        name: 'Colegio Cercano',
        type: 'colegio',
        center: { latitude: base.latitude + 0.0009, longitude: base.longitude },
        radiusM: 20,
      })
      .expect(201);
    expect(zone.body.recompute.queued).toBe(true);

    await runPriorityJobsTick();
    const raised = await request(app)
      .get(`/v1/reports/${created.body.id}`)
      .set('Authorization', `Bearer ${municipalToken}`)
      .expect(200);
    const raisedScore = raised.body.priority.score as number;
    expect(raisedScore).toBeGreaterThan(24);
    expect(raisedScore).toBeLessThan(27);
    expect(raised.body.priority.breakdown.proximity).toMatchObject({
      zoneName: 'Colegio Cercano',
      zoneType: 'colegio',
    });
    const edgeDistance = raised.body.priority.breakdown.proximity.distanceM as number;
    expect(edgeDistance).toBeGreaterThan(70);
    expect(edgeDistance).toBeLessThan(90);

    // A zone at 600 m is beyond the 300 m influence window.
    await request(app)
      .post('/v1/zones')
      .set('Authorization', `Bearer ${adminToken}`)
      .send({
        name: 'Humedal Lejano',
        type: 'cuerpo_agua',
        center: { latitude: base.latitude + 0.0054, longitude: base.longitude },
        radiusM: 20,
      })
      .expect(201);
    await runPriorityJobsTick();
    const unchanged = await request(app)
      .get(`/v1/reports/${created.body.id}`)
      .set('Authorization', `Bearer ${municipalToken}`)
      .expect(200);
    expect(unchanged.body.priority.score).toBe(raisedScore);

    await request(app)
      .delete(`/v1/zones/${zone.body.id}`)
      .set('Authorization', `Bearer ${adminToken}`)
      .expect(200);
    await runPriorityJobsTick();
    const dropped = await request(app)
      .get(`/v1/reports/${created.body.id}`)
      .set('Authorization', `Bearer ${municipalToken}`)
      .expect(200);
    expect(dropped.body.priority.score).toBe(12);

    const jobs = await query<{ status: string; affected_count: number }>(
      `SELECT status, affected_count FROM priority_jobs ORDER BY id DESC LIMIT 3`,
    );
    expect(jobs.rows.every((row) => row.status === 'done')).toBe(true);
  }, 90_000);

  it('serves bbox results without citizen identity, caps at 500 and sorts by priority', async () => {
    const otherImage = await putImage(otherCitizenId, await makeJpeg(500, 400));
    await request(app)
      .post('/v1/reports')
      .set('Authorization', `Bearer ${otherCitizenToken}`)
      .send(
        body({
          imageKey: otherImage,
          clientUuid: randomUUID(),
          latitude: 4.705,
          longitude: -74.075,
          categoryId: 8,
          severity: 2,
        }),
      )
      .expect(201);

    const response = await request(app)
      .get('/v1/reports?bbox=-74.4,4.4,-74.0,4.8&pageSize=100')
      .set('Authorization', `Bearer ${citizenToken}`)
      .expect(200);
    expect(response.body.total).toBeLessThanOrEqual(500);
    expect(response.body.items.length).toBeGreaterThan(1);
    for (const item of response.body.items) {
      expect(item).not.toHaveProperty('userId');
      expect(item).not.toHaveProperty('clientUuid');
      expect(item).not.toHaveProperty('notes');
    }

    const sorted = await request(app)
      .get('/v1/reports?sort=priority&pageSize=10')
      .set('Authorization', `Bearer ${citizenToken}`)
      .expect(200);
    const scores = sorted.body.items.map(
      (item: { priority: { score: number } }) => item.priority.score,
    );
    expect([...scores].sort((left, right) => right - left)).toEqual(scores);

    const hazardous = await request(app)
      .get('/v1/reports?stream=peligroso&pageSize=100')
      .set('Authorization', `Bearer ${citizenToken}`)
      .expect(200);
    expect(hazardous.body.items.length).toBeGreaterThan(0);
    for (const item of hazardous.body.items) {
      expect(item.category.stream.code).toBe('peligroso');
    }
  }, 60_000);

  it('maps stale expectedStatus to 409 and invalid transitions to 422', async () => {
    const image = await putImage(citizenId, await makeJpeg(400, 300));
    const created = await request(app)
      .post('/v1/reports')
      .set('Authorization', `Bearer ${citizenToken}`)
      .send(
        body({
          imageKey: image,
          clientUuid: randomUUID(),
          latitude: 4.44,
          longitude: -74.44,
          categoryId: 8,
          severity: 1,
        }),
      )
      .expect(201);

    const conflict = await request(app)
      .patch(`/v1/reports/${created.body.id}/status`)
      .set('Authorization', `Bearer ${municipalToken}`)
      .send({ status: 'en_atencion', expectedStatus: 'en_atencion' })
      .expect(409);
    expect(conflict.body.code).toBe('STATUS_CONFLICT');

    const invalid = await request(app)
      .patch(`/v1/reports/${created.body.id}/status`)
      .set('Authorization', `Bearer ${municipalToken}`)
      .send({ status: 'resuelto', expectedStatus: 'pendiente' })
      .expect(422);
    expect(invalid.body.code).toBe('INVALID_TRANSITION');

    await request(app)
      .patch(`/v1/reports/${created.body.id}/status`)
      .set('Authorization', `Bearer ${citizenToken}`)
      .send({ status: 'en_atencion' })
      .expect(403);
  }, 60_000);

  it('recomputes the active reports of a category after a type_weight change', async () => {
    const image = await putImage(citizenId, await makeJpeg(400, 300));
    const created = await request(app)
      .post('/v1/reports')
      .set('Authorization', `Bearer ${citizenToken}`)
      .send(
        body({
          imageKey: image,
          clientUuid: randomUUID(),
          latitude: 4.43,
          longitude: -74.43,
          categoryId: 12,
          severity: 1,
        }),
      )
      .expect(201);
    expect(created.body.priority.breakdown.type.value).toBe(20);
    expect(created.body.priority.score).toBe(12);

    await query(`UPDATE categories SET type_weight = 100 WHERE slug = 'papel'`);
    const summary = await recomputeActiveReports({ categorySlug: 'papel' });
    expect(summary.recomputed).toBeGreaterThanOrEqual(1);

    const updated = await request(app)
      .get(`/v1/reports/${created.body.id}`)
      .set('Authorization', `Bearer ${municipalToken}`)
      .expect(200);
    expect(updated.body.priority.breakdown.type.value).toBe(100);
    expect(updated.body.priority.breakdown.configVersion).toBe(4);
    expect(updated.body.priority.score).toBe(60);

    await query(`UPDATE categories SET type_weight = 20 WHERE slug = 'papel'`);
    await recomputeActiveReports({ categorySlug: 'papel' });
  }, 60_000);

  it('filters recycling points with PostGIS and array containment', async () => {
    const at = { latitude: 4.62, longitude: -74.22 };
    const created = await request(app)
      .post('/v1/recycling-points')
      .set('Authorization', `Bearer ${adminToken}`)
      .send({
        name: 'Punto de reciclaje integral',
        type: 'centro_acopio',
        location: at,
        address: 'Cra. 1 # 2-3',
        schedule: 'Lun–Vie 8:00–18:00',
        acceptedStreams: ['aprovechable', 'aprovechable'],
        acceptedCategoryIds: [8, 8, 9],
      })
      .expect(201);
    expect(created.body.acceptedStreams).toEqual(['aprovechable']);
    expect(created.body.acceptedCategoryIds).toEqual([8, 9]);

    const elsewhere = await request(app)
      .post('/v1/recycling-points')
      .set('Authorization', `Bearer ${adminToken}`)
      .send({
        name: 'Punto móvil del norte',
        type: 'punto_movil',
        location: { latitude: 4.4, longitude: -74.4 },
        acceptedStreams: ['organico'],
        acceptedCategoryIds: [6],
      })
      .expect(201);

    const indexes = await query<{ indexname: string }>(
      `SELECT i.relname AS indexname FROM pg_index ix
       JOIN pg_class i ON i.oid = ix.indexrelid
       JOIN pg_class t ON t.oid = ix.indrelid
       WHERE t.relname = 'recycling_points'`,
    );
    expect(indexes.rows.map((row) => row.indexname)).toEqual(
      expect.arrayContaining([
        'recycling_points_location_gix',
        'recycling_points_active_idx',
        'recycling_points_streams_gin',
        'recycling_points_categories_gin',
      ]),
    );

    const ids = (body: unknown): string[] => (body as { id: string }[]).map((point) => point.id);
    const headers = { Authorization: `Bearer ${citizenToken}` };

    const all = await request(app).get('/v1/recycling-points').set(headers).expect(200);
    expect(ids(all.body)).toContain(created.body.id);

    const inBbox = await request(app)
      .get('/v1/recycling-points?bbox=-74.23,4.61,-74.21,4.63')
      .set(headers)
      .expect(200);
    expect(ids(inBbox.body)).toEqual([created.body.id]);

    const near = await request(app)
      .get('/v1/recycling-points?near=4.62,-74.22,100')
      .set(headers)
      .expect(200);
    expect(ids(near.body)).toEqual([created.body.id]);

    const materials = await request(app)
      .get('/v1/recycling-points?stream=aprovechable&categoryId=9')
      .set(headers)
      .expect(200);
    expect(ids(materials.body)).toContain(created.body.id);
    expect(ids(materials.body)).not.toContain(elsewhere.body.id);

    const mismatch = await request(app)
      .get('/v1/recycling-points?stream=organico&categoryId=9')
      .set(headers)
      .expect(200);
    expect(ids(mismatch.body)).not.toContain(created.body.id);
    expect(ids(mismatch.body)).not.toContain(elsewhere.body.id);

    const inactiveCategory = await request(app)
      .post('/v1/recycling-points')
      .set('Authorization', `Bearer ${adminToken}`)
      .send({
        name: 'Punto con categoría inexistente',
        type: 'contenedor',
        location: at,
        acceptedStreams: ['aprovechable'],
        acceptedCategoryIds: [99_999],
      })
      .expect(422);
    expect(inactiveCategory.body.code).toBe('VALIDATION_ERROR');
    expect(inactiveCategory.body.errors).toEqual([
      expect.objectContaining({ path: 'acceptedCategoryIds' }),
    ]);

    const deleted = await request(app)
      .delete(`/v1/recycling-points/${created.body.id}`)
      .set('Authorization', `Bearer ${adminToken}`)
      .expect(200);
    expect(deleted.body.isActive).toBe(false);

    const afterDelete = await request(app)
      .get('/v1/recycling-points?bbox=-74.23,4.61,-74.21,4.63')
      .set(headers)
      .expect(200);
    expect(ids(afterDelete.body)).not.toContain(created.body.id);

    const missing = await request(app)
      .delete(`/v1/recycling-points/${randomUUID()}`)
      .set('Authorization', `Bearer ${adminToken}`)
      .expect(404);
    expect(missing.body.code).toBe('RECYCLING_POINT_NOT_FOUND');
  }, 60_000);
});

describeDb('D8 notifications outbox (integration)', () => {
  let app: ReturnType<typeof createApp>;
  let config: AppConfig;
  let citizenToken: string;
  let municipalToken: string;

  function senderRecording(results: Array<{ ok: boolean; code?: string }>): {
    sender: FcmSender;
    calls: Array<{ token: string; channelId: string; clickAction: string }>;
  } {
    const calls: Array<{ token: string; channelId: string; clickAction: string }> = [];
    let index = 0;
    return {
      calls,
      sender: {
        async send(message) {
          calls.push({
            token: message.token,
            channelId: message.channelId,
            clickAction: message.clickAction,
          });
          const result = results[Math.min(index, results.length - 1)] ?? { ok: true };
          index += 1;
          return result;
        },
      },
    };
  }

  async function nextPendingReport(offset: number): Promise<{ id: string; userId: string }> {
    const rows = await query<{ id: string; user_id: string }>(
      `SELECT id, user_id FROM reports WHERE status = 'pendiente'
       ORDER BY created_at ASC LIMIT 1 OFFSET $1`,
      [offset],
    );
    const row = rows.rows[0];
    if (row === undefined) throw new Error('seeded pending report missing');
    return { id: row.id, userId: row.user_id };
  }

  async function patchStatus(
    reportId: string,
    status: 'en_atencion' | 'resuelto' | 'pendiente',
    extra: Record<string, unknown> = {},
  ) {
    return request(app)
      .patch(`/v1/reports/${reportId}/status`)
      .set('Authorization', `Bearer ${municipalToken}`)
      .send({ status, ...extra });
  }

  beforeAll(async () => {
    await resetDatabase();
    config = loadConfig();
    const users = await query<{ id: string; email: string }>(
      `SELECT id, email FROM users WHERE email IN ('test@ecosoft.local', 'entidad@ecosoft.local')`,
    );
    const citizen = users.rows.find((row) => row.email === 'test@ecosoft.local');
    const municipal = users.rows.find((row) => row.email === 'entidad@ecosoft.local');
    if (citizen === undefined || municipal === undefined) throw new Error('seed users missing');
    citizenToken = await signAccessToken({ userId: citizen.id, role: 'citizen' }, config.jwtSecret);
    municipalToken = await signAccessToken(
      { userId: municipal.id, role: 'municipal' },
      config.jwtSecret,
    );
    app = createApp({
      config,
      logger: silentLogger(),
      checkDatabase: async () => ({ ok: true, latencyMs: 1 }),
      checkStorage: async () => ({ ok: true, latencyMs: 1 }),
    });
  }, 180_000);

  afterAll(async () => {
    await closePool();
  });

  it('enqueues the notification inside the status change and drains the outbox', async () => {
    const report = await nextPendingReport(0);
    await request(app)
      .post('/v1/devices')
      .set('Authorization', `Bearer ${citizenToken}`)
      .send({ fcmToken: 'token-valid-aaaaaaaa' })
      .expect(204);

    const changed = await patchStatus(report.id, 'en_atencion');
    expect(changed.status).toBe(200);
    expect(changed.body.status).toBe('en_atencion');

    const notification = await query<{
      id: string;
      title: string;
      body: string;
      user_id: string;
      data: { reportId?: string; status?: string; type?: string };
    }>(
      `SELECT n.id, n.title, n.body, n.user_id, n.data
       FROM notifications n WHERE n.report_id = $1 AND n.type = 'report_status'`,
      [report.id],
    );
    expect(notification.rows).toHaveLength(1);
    expect(notification.rows[0]!.user_id).toBe(report.userId);
    expect(notification.rows[0]!.title).toBe('Tu reporte está en atención');
    expect(notification.rows[0]!.data.status).toBe('en_atencion');
    expect(notification.rows[0]!.data.type).toBe('report_status');

    const outbox = await query<{ id: number; status: string }>(
      `SELECT id, status FROM notification_outbox WHERE notification_id = $1`,
      [notification.rows[0]!.id],
    );
    expect(outbox.rows[0]!.status).toBe('pending');

    const { sender, calls } = senderRecording([{ ok: true }]);
    const processed = await runNotificationJobsTick({ sender });
    expect(processed).toBeGreaterThanOrEqual(1);
    expect(calls.length).toBeGreaterThanOrEqual(1);
    expect(calls[0]!.channelId).toBe('report_status');
    expect(calls[0]!.clickAction).toBe('OPEN_REPORT');

    const after = await query<{ status: string; sent_at: Date | null }>(
      `SELECT status, sent_at FROM notification_outbox WHERE notification_id = $1`,
      [notification.rows[0]!.id],
    );
    expect(after.rows[0]!.status).toBe('sent');
    expect(after.rows[0]!.sent_at).not.toBeNull();

    // A FCM failure never reverts the status change.
    const reportAfter = await query<{ status: string }>(
      `SELECT status FROM reports WHERE id = $1`,
      [report.id],
    );
    expect(reportAfter.rows[0]!.status).toBe('en_atencion');
  }, 60_000);

  it('deactivates invalid tokens and marks the row failed without retry', async () => {
    const report = await nextPendingReport(1);
    await request(app)
      .post('/v1/devices')
      .set('Authorization', `Bearer ${citizenToken}`)
      .send({ fcmToken: 'token-invalid-bbbb' })
      .expect(204);

    expect((await patchStatus(report.id, 'en_atencion')).status).toBe(200);

    const { sender } = senderRecording([{ ok: false, code: 'UNREGISTERED' }]);
    await runNotificationJobsTick({ sender });

    const token = await query<{ is_active: boolean }>(
      `SELECT is_active FROM device_tokens WHERE fcm_token = 'token-invalid-bbbb'`,
    );
    expect(token.rows[0]!.is_active).toBe(false);

    const outbox = await query<{ status: string; error: string | null }>(
      `SELECT o.status, o.error
       FROM notification_outbox o
       JOIN notifications n ON n.id = o.notification_id
       WHERE n.report_id = $1 AND n.type = 'report_status'`,
      [report.id],
    );
    expect(outbox.rows[0]!.status).toBe('failed');
    expect(outbox.rows[0]!.error).toContain('UNREGISTERED');
  }, 60_000);

  it('drains as failed(push_disabled) when push is disabled but keeps the inbox row', async () => {
    const report = await nextPendingReport(2);
    expect((await patchStatus(report.id, 'en_atencion')).status).toBe(200);

    const processed = await runNotificationJobsTick({ sender: null });
    expect(processed).toBeGreaterThanOrEqual(1);

    const rows = await query<{ o_status: string; o_error: string; n_id: string }>(
      `SELECT o.status AS o_status, o.error AS o_error, n.id AS n_id
       FROM notification_outbox o
       JOIN notifications n ON n.id = o.notification_id
       WHERE n.report_id = $1 AND n.type = 'report_status'`,
      [report.id],
    );
    expect(rows.rows[0]!.o_status).toBe('failed');
    expect(rows.rows[0]!.o_error).toBe('push_disabled');

    const inbox = await query<{ id: string }>(`SELECT id FROM notifications WHERE report_id = $1`, [
      report.id,
    ]);
    expect(inbox.rows).toHaveLength(1);
  }, 60_000);

  it('serves the inbox endpoints for the owning citizen only', async () => {
    const list = await request(app)
      .get('/v1/notifications')
      .set('Authorization', `Bearer ${citizenToken}`)
      .expect(200);
    expect(list.body.total).toBeGreaterThanOrEqual(1);
    expect(list.body.unreadCount).toBeGreaterThanOrEqual(0);

    const notificationId = list.body.items[0]!.id as string;
    await request(app)
      .patch(`/v1/notifications/${notificationId}/read`)
      .set('Authorization', `Bearer ${citizenToken}`)
      .expect(204);

    // A notification of the seeded citizen is invisible to another citizen.
    const other = await new PgUsersRepository().createLocal({
      email: `other-${randomUUID()}@ecosoft.local`,
      passwordHash: '$argon2id$v=19$m=19456,t=2,p=1$test$hash',
      displayName: 'Otro Ciudadano',
    });
    const otherToken = await signAccessToken(
      { userId: other.id, role: 'citizen' },
      config.jwtSecret,
    );
    await request(app)
      .patch(`/v1/notifications/${notificationId}/read`)
      .set('Authorization', `Bearer ${otherToken}`)
      .expect(404);
  }, 60_000);
});
