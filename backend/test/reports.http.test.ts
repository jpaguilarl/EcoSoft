import { Readable } from 'node:stream';
import request from 'supertest';
import { describe, expect, it, vi } from 'vitest';
import { AppError } from '../src/lib/http-error.js';
import { CITIZEN_ID, buildReportsHarness, sampleReport } from './fixtures/reports.js';

const CLIENT_UUID = '11111111-1111-4111-8111-111111111111';

describe('contextual assistant', () => {
  it('keeps the local answer available when the optional provider is disabled', async () => {
    vi.stubEnv('GEMINI_API_KEY', '');
    try {
      const { app, citizenToken } = await buildReportsHarness();
      const payload = {
        topic: 'severity',
        guidance: 'Elige la severidad según el riesgo observado.',
      };
      await request(app).post('/v1/reports/assistant').send(payload).expect(401);
      const response = await request(app)
        .post('/v1/reports/assistant')
        .set('Authorization', `Bearer ${citizenToken}`)
        .send(payload)
        .expect(200);
      expect(response.body).toEqual({ answer: null });
    } finally {
      vi.unstubAllEnvs();
    }
  });

  it('passes only the approved context and reads the provider response', async () => {
    vi.stubEnv('GEMINI_API_KEY', 'test-key');
    vi.stubEnv('GEMINI_MODEL', 'gemini-test');
    const provider = vi.fn(async () =>
      Response.json({
        candidates: [{ content: { parts: [{ text: 'Describe el riesgo que observas.' }] } }],
      }),
    );
    vi.stubGlobal('fetch', provider);
    try {
      const { app, citizenToken } = await buildReportsHarness();
      const payload = {
        topic: 'severity',
        guidance: 'Elige la severidad según el riesgo observado.',
      };
      const response = await request(app)
        .post('/v1/reports/assistant')
        .set('Authorization', `Bearer ${citizenToken}`)
        .send(payload)
        .expect(200);
      expect(response.body).toEqual({ answer: 'Describe el riesgo que observas.' });
      expect(provider).toHaveBeenCalledWith(
        'https://generativelanguage.googleapis.com/v1beta/models/gemini-test:generateContent',
        expect.objectContaining({ body: expect.stringContaining('riesgo observado') }),
      );
    } finally {
      vi.unstubAllGlobals();
      vi.unstubAllEnvs();
    }
  });
});

function validBody(): Record<string, unknown> {
  return {
    clientUuid: CLIENT_UUID,
    categoryId: 1,
    imageKey: `reports/${CITIZEN_ID}/foto.jpg`,
    latitude: 4.71104,
    longitude: -74.07209,
    accuracyM: 8.5,
    capturedAt: new Date(Date.now() - 60_000).toISOString(),
    severity: 3,
    notes: 'Frente al parque, lleva tres días.',
    aiLabels: [
      { text: 'Debris', confidence: 0.87 },
      { text: 'Waste', confidence: 0.74 },
    ],
    aiSuggested: true,
  };
}

describe('D3 authorization guards', () => {
  it('answers 401 without a bearer token', async () => {
    const { app } = await buildReportsHarness();
    for (const path of ['/v1/categories', '/v1/streams', '/v1/reports', '/v1/zones']) {
      const response = await request(app).get(path).expect(401);
      expect(response.body.code).toBe('UNAUTHORIZED');
    }
    await request(app).post('/v1/uploads').send({}).expect(401);
    await request(app).post('/v1/reports').send({}).expect(401);
  });

  it('forbids citizens from changing status and managing zones', async () => {
    const { app, citizenToken } = await buildReportsHarness();
    const status = await request(app)
      .patch(`/v1/reports/${sampleReport().id}/status`)
      .set('Authorization', `Bearer ${citizenToken}`)
      .send({ status: 'en_atencion' })
      .expect(403);
    expect(status.body.code).toBe('FORBIDDEN');

    const zone = await request(app)
      .post('/v1/zones')
      .set('Authorization', `Bearer ${citizenToken}`)
      .send({
        name: 'Colegio',
        type: 'colegio',
        center: { latitude: 4.7, longitude: -74 },
        radiusM: 80,
      })
      .expect(403);
    expect(zone.body.code).toBe('FORBIDDEN');

    await request(app)
      .delete(`/v1/zones/${sampleReport().id}`)
      .set('Authorization', `Bearer ${citizenToken}`)
      .expect(403);
  });

  it('forbids municipal users from creating reports and uploads', async () => {
    const { app, municipalToken } = await buildReportsHarness();
    await request(app)
      .post('/v1/reports')
      .set('Authorization', `Bearer ${municipalToken}`)
      .send(validBody())
      .expect(403);
    await request(app)
      .post('/v1/uploads')
      .set('Authorization', `Bearer ${municipalToken}`)
      .send({ contentType: 'image/jpeg', sizeBytes: 1000 })
      .expect(403);
  });

  it('allows municipal users to read the catalog and reserves zone creation for admins', async () => {
    const { app, municipalToken, adminToken } = await buildReportsHarness();
    await request(app)
      .get('/v1/categories')
      .set('Authorization', `Bearer ${municipalToken}`)
      .expect(200);
    await request(app)
      .post('/v1/zones')
      .set('Authorization', `Bearer ${municipalToken}`)
      .expect(403);
    const created = await request(app)
      .post('/v1/zones')
      .set('Authorization', `Bearer ${adminToken}`)
      .send({
        name: 'Colegio San José',
        type: 'colegio',
        center: { latitude: 4.7105, longitude: -74.073 },
        radiusM: 80,
      })
      .expect(201);
    expect(created.body.weight).toBe(0.9);
  });
});

describe('POST /v1/reports validation', () => {
  it('rejects invalid bodies with 422 and field errors', async () => {
    const { app, citizenToken } = await buildReportsHarness();
    const cases = [
      { severity: 0 },
      { severity: 4 },
      { notes: 'x'.repeat(281) },
      { aiLabels: Array.from({ length: 11 }, () => ({ text: 'x', confidence: 0.5 })) },
      { capturedAt: new Date(Date.now() + 10 * 60_000).toISOString() },
      { capturedAt: new Date(Date.now() - 31 * 24 * 60 * 60_000).toISOString() },
      { latitude: 91 },
      { longitude: -181 },
      { categoryId: 0 },
      { clientUuid: 'not-a-uuid' },
    ];

    for (const override of cases) {
      const response = await request(app)
        .post('/v1/reports')
        .set('Authorization', `Bearer ${citizenToken}`)
        .send({ ...validBody(), ...override })
        .expect(422);
      expect(response.body.code).toBe('VALIDATION_ERROR');
    }
  });

  it('rejects unknown categories with 404 and inactive ones with 422', async () => {
    const { app, citizenToken, reports } = await buildReportsHarness();
    reports.createImpl = async () => {
      throw new AppError('NOT_FOUND', 'The requested category does not exist.');
    };
    const missing = await request(app)
      .post('/v1/reports')
      .set('Authorization', `Bearer ${citizenToken}`)
      .send(validBody())
      .expect(404);
    expect(missing.body.code).toBe('NOT_FOUND');

    reports.createImpl = async () => {
      throw new AppError('CATEGORY_INACTIVE', 'The requested category is not active.');
    };
    const inactive = await request(app)
      .post('/v1/reports')
      .set('Authorization', `Bearer ${citizenToken}`)
      .send(validBody())
      .expect(422);
    expect(inactive.body.code).toBe('CATEGORY_INACTIVE');
  });

  it('ignores client typeWeight and stream and never forwards them', async () => {
    const { app, citizenToken, reports } = await buildReportsHarness();
    const response = await request(app)
      .post('/v1/reports')
      .set('Authorization', `Bearer ${citizenToken}`)
      .send({ ...validBody(), typeWeight: 1, stream: 'papel' })
      .expect(201);

    const call = reports.createCalls[0];
    expect(call).toBeDefined();
    expect(call?.input).not.toHaveProperty('typeWeight');
    expect(call?.input).not.toHaveProperty('stream');
    expect(response.body.category.stream).toEqual({
      code: 'peligroso',
      name: 'Peligrosos',
      color: 'rojo',
      colorToken: 'stream-red',
    });
    expect(response.body.priority.breakdown.type.value).toBe(100);
    expect(response.body.priority.breakdown.configVersion).toBe(2);
  });

  it('is idempotent: the same clientUuid answers 200 with the same report', async () => {
    const { app, citizenToken, reports } = await buildReportsHarness();
    const first = await request(app)
      .post('/v1/reports')
      .set('Authorization', `Bearer ${citizenToken}`)
      .send(validBody())
      .expect(201);
    const second = await request(app)
      .post('/v1/reports')
      .set('Authorization', `Bearer ${citizenToken}`)
      .send(validBody())
      .expect(200);

    expect(second.body.id).toBe(first.body.id);
    expect(reports.createCalls).toHaveLength(2);
  });
});

describe('GET /v1/reports', () => {
  it('returns summaries without citizen identity, notes or imageUrl', async () => {
    const { app, citizenToken } = await buildReportsHarness();
    const response = await request(app)
      .get('/v1/reports?page=1&pageSize=20')
      .set('Authorization', `Bearer ${citizenToken}`)
      .expect(200);

    expect(response.body).toMatchObject({ page: 1, pageSize: 20, total: 1 });
    const item = response.body.items[0] as Record<string, unknown>;
    expect(item).not.toHaveProperty('userId');
    expect(item).not.toHaveProperty('clientUuid');
    expect(item).not.toHaveProperty('notes');
    expect(item).not.toHaveProperty('imageUrl');
    expect(item.thumbUrl).toMatch(/^\/v1\/media\/reports\//);
    expect(item.distanceToNearestZoneM).toBe(54.2);
    expect(item).toHaveProperty('recurrence');
  });

  it('validates bbox ordering and the page size limit', async () => {
    const { app, citizenToken } = await buildReportsHarness();
    await request(app)
      .get('/v1/reports?bbox=-74.1,4.7,-74.2,4.8')
      .set('Authorization', `Bearer ${citizenToken}`)
      .expect(422);
    await request(app)
      .get('/v1/reports?bbox=1,2,3')
      .set('Authorization', `Bearer ${citizenToken}`)
      .expect(422);
    await request(app)
      .get('/v1/reports?pageSize=101')
      .set('Authorization', `Bearer ${citizenToken}`)
      .expect(422);
    await request(app)
      .get('/v1/reports?priority=urgente')
      .set('Authorization', `Bearer ${citizenToken}`)
      .expect(422);
  });

  it('passes filters and sort to the service', async () => {
    const { app, citizenToken, reports } = await buildReportsHarness();
    await request(app)
      .get(
        '/v1/reports?bbox=-74.1,4.6,-74.0,4.8&priority=alta,media&status=pendiente&stream=peligroso&sort=priority&page=2&pageSize=10',
      )
      .set('Authorization', `Bearer ${citizenToken}`)
      .expect(200);

    const call = reports.listCalls[0] as {
      repoFilter: Record<string, unknown>;
    };
    expect(call.repoFilter).toMatchObject({
      bbox: { minLng: -74.1, minLat: 4.6, maxLng: -74, maxLat: 4.8 },
      priorities: ['alta', 'media'],
      statuses: ['pendiente'],
      stream: 'peligroso',
      sort: 'priority',
      page: 2,
      pageSize: 10,
      mine: false,
      viewerId: CITIZEN_ID,
    });
  });

  it('forces mine=true and recent order for /reports/mine', async () => {
    const { app, citizenToken, reports } = await buildReportsHarness();
    await request(app)
      .get('/v1/reports/mine?sort=priority&mine=false')
      .set('Authorization', `Bearer ${citizenToken}`)
      .expect(200);
    const call = reports.listCalls[0] as { repoFilter: Record<string, unknown> };
    expect(call.repoFilter.mine).toBe(true);
    expect(call.repoFilter.sort).toBe('recent');
  });
});

describe('GET /v1/reports/{id}', () => {
  it('hides notes and history from a non-owner citizen', async () => {
    const { app, otherCitizenToken } = await buildReportsHarness();
    const response = await request(app)
      .get(`/v1/reports/${sampleReport().id}`)
      .set('Authorization', `Bearer ${otherCitizenToken}`)
      .expect(200);
    expect(response.body).not.toHaveProperty('notes');
    expect(response.body).not.toHaveProperty('statusHistory');
    expect(response.body.imageUrl).toMatch(/^\/v1\/media\/reports\//);
  });

  it('shows notes and history to the owner and to municipal users', async () => {
    const { app, citizenToken, municipalToken } = await buildReportsHarness();
    for (const token of [citizenToken, municipalToken]) {
      const response = await request(app)
        .get(`/v1/reports/${sampleReport().id}`)
        .set('Authorization', `Bearer ${token}`)
        .expect(200);
      expect(response.body.notes).toBe('Frente al parque, lleva tres días.');
      expect(response.body.statusHistory).toHaveLength(1);
    }
  });

  it('answers 404 for unknown ids', async () => {
    const { app, citizenToken, reports } = await buildReportsHarness();
    reports.getImpl = async () => {
      throw new AppError('NOT_FOUND', 'The requested report does not exist.');
    };
    await request(app)
      .get(`/v1/reports/${sampleReport().id}`)
      .set('Authorization', `Bearer ${citizenToken}`)
      .expect(404);
  });
});

describe('GET /v1/reports/{id}/history', () => {
  it('rejects non-owners with 403', async () => {
    const { app, otherCitizenToken, reports } = await buildReportsHarness();
    reports.historyImpl = async () => {
      throw new AppError('FORBIDDEN', 'Only the owner or a municipal entity can read the history.');
    };
    await request(app)
      .get(`/v1/reports/${sampleReport().id}/history`)
      .set('Authorization', `Bearer ${otherCitizenToken}`)
      .expect(403);
  });
});

describe('PATCH /v1/reports/{id}/status', () => {
  it('changes status for municipal users and returns history', async () => {
    const { app, municipalToken, reports } = await buildReportsHarness();
    const response = await request(app)
      .patch(`/v1/reports/${sampleReport().id}/status`)
      .set('Authorization', `Bearer ${municipalToken}`)
      .send({ status: 'en_atencion', expectedStatus: 'pendiente', note: 'Brigada asignada.' })
      .expect(200);
    expect(response.body.status).toBe('en_atencion');
    expect(response.body.statusHistory).toHaveLength(1);
    expect(reports.changeStatusImpl).toBeUndefined();
  });

  it('maps a stale expectedStatus to 409', async () => {
    const { app, municipalToken, reports } = await buildReportsHarness();
    reports.changeStatusImpl = async () => {
      throw new AppError('STATUS_CONFLICT', 'The report is currently en_atencion.');
    };
    const response = await request(app)
      .patch(`/v1/reports/${sampleReport().id}/status`)
      .set('Authorization', `Bearer ${municipalToken}`)
      .send({ status: 'en_atencion', expectedStatus: 'pendiente' })
      .expect(409);
    expect(response.body.code).toBe('STATUS_CONFLICT');
  });

  it('maps an invalid transition to 422', async () => {
    const { app, municipalToken, reports } = await buildReportsHarness();
    reports.changeStatusImpl = async () => {
      throw new AppError(
        'INVALID_TRANSITION',
        'The transition pendiente → resuelto is not allowed.',
      );
    };
    const response = await request(app)
      .patch(`/v1/reports/${sampleReport().id}/status`)
      .set('Authorization', `Bearer ${municipalToken}`)
      .send({ status: 'resuelto', expectedStatus: 'pendiente' })
      .expect(422);
    expect(response.body.code).toBe('INVALID_TRANSITION');
  });
});

describe('POST /v1/uploads', () => {
  it('creates a presigned target for citizens', async () => {
    const { app, citizenToken, uploads } = await buildReportsHarness();
    const response = await request(app)
      .post('/v1/uploads')
      .set('Authorization', `Bearer ${citizenToken}`)
      .send({ contentType: 'image/jpeg', sizeBytes: 2_450_000 })
      .expect(200);

    expect(response.body).toMatchObject({
      method: 'PUT',
      headers: { 'Content-Type': 'image/jpeg' },
    });
    expect(response.body.key).toMatch(new RegExp(`^reports/${CITIZEN_ID}/`));
    expect(uploads.calls[0]).toMatchObject({ userId: CITIZEN_ID, contentType: 'image/jpeg' });
  });

  it('rejects unsupported types and oversized files with 422', async () => {
    const { app, citizenToken } = await buildReportsHarness();
    await request(app)
      .post('/v1/uploads')
      .set('Authorization', `Bearer ${citizenToken}`)
      .send({ contentType: 'image/gif', sizeBytes: 1000 })
      .expect(422);
    await request(app)
      .post('/v1/uploads')
      .set('Authorization', `Bearer ${citizenToken}`)
      .send({ contentType: 'image/jpeg', sizeBytes: 8 * 1024 * 1024 + 1 })
      .expect(422);
  });
});

describe('GET /v1/media/{key}', () => {
  it('requires authentication', async () => {
    const { app } = await buildReportsHarness();
    await request(app).get(`/v1/media/reports/${CITIZEN_ID}/foto.jpg`).expect(401);
  });

  it('rejects traversal, encoded traversal and absolute URLs', async () => {
    const { app, citizenToken } = await buildReportsHarness();
    for (const key of [
      'reports/../../etc/passwd',
      'reports%2F..%2F..%2Fetc%2Fpasswd',
      'https%3A%2F%2Fevil.example%2Ffoto.jpg',
      'other/reports/foto.jpg',
    ]) {
      const response = await request(app)
        .get(`/v1/media/${key}`)
        .set('Authorization', `Bearer ${citizenToken}`);
      expect([400, 404]).toContain(response.status);
      if (response.status === 400) expect(response.body.code).toBe('INVALID_IMAGE_KEY');
    }
  });

  it('serves images with ETag and private caching for any authenticated user', async () => {
    const { app, citizenToken, municipalToken, media } = await buildReportsHarness();
    const key = `reports/${CITIZEN_ID}/foto.jpg`;
    const payload = Buffer.from('sanitized-jpeg-bytes');
    media.openImpl = async () => ({
      stream: Readable.from(payload),
      contentLength: payload.byteLength,
      contentType: 'image/jpeg',
      etag: 'etag-123',
    });

    const response = await request(app)
      .get(`/v1/media/${key}`)
      .set('Authorization', `Bearer ${municipalToken}`);
    expect(response.status).toBe(200);
    expect(response.headers['content-type']).toContain('image/jpeg');
    expect(response.headers.etag).toBe('"etag-123"');
    expect(response.headers['cache-control']).toBe('private, max-age=86400');

    await request(app)
      .get(`/v1/media/${key}`)
      .set('Authorization', `Bearer ${citizenToken}`)
      .expect(200);
  });

  it('answers 404 IMAGE_NOT_FOUND when the object is missing', async () => {
    const { app, citizenToken } = await buildReportsHarness();
    const response = await request(app)
      .get(`/v1/media/reports/${CITIZEN_ID}/foto.jpg`)
      .set('Authorization', `Bearer ${citizenToken}`)
      .expect(404);
    expect(response.body.code).toBe('IMAGE_NOT_FOUND');
  });
});

describe('D7 prioritized inbox', () => {
  const DAY_MS = 24 * 60 * 60 * 1000;

  it('defaults to active reports from the last 90 days sorted by score', async () => {
    const { app, municipalToken, reports } = await buildReportsHarness();

    const response = await request(app)
      .get('/v1/reports/prioritized')
      .set('Authorization', `Bearer ${municipalToken}`)
      .expect(200);

    expect(response.body.counts.byPriority).toEqual({ alta: 1, media: 0, baja: 0 });
    expect(response.body.counts.byStatus).toEqual({
      pendiente: 1,
      en_atencion: 0,
      resuelto: 0,
    });
    const item = response.body.items[0];
    expect(item.nearestZone).toEqual({
      id: 'zone-1',
      name: 'Colegio San José',
      type: 'colegio',
      distanceToEdgeM: 200,
    });
    expect(item.priority.breakdown.configVersion).toBe(2);

    const query = reports.listCalls.find(
      (call) =>
        typeof call === 'object' &&
        call !== null &&
        'repoFilter' in call &&
        (call as { repoFilter: { sort: string } }).repoFilter.sort === 'priority',
    ) as { repoFilter: { statuses: string[]; from: string; sort: string } } | undefined;
    expect(query).toBeDefined();
    expect(query?.repoFilter.statuses).toEqual(['pendiente', 'en_atencion']);
    expect(query?.repoFilter.sort).toBe('priority');
    const from = new Date(query?.repoFilter.from ?? 0).getTime();
    expect(from).toBeLessThan(Date.now() - 89 * DAY_MS);
  });

  it('passes every filter, including the sensitive zone, to the repository', async () => {
    const { app, municipalToken, reports } = await buildReportsHarness();
    const zoneId = '11111111-2222-4333-8444-555555555555';

    await request(app)
      .get('/v1/reports/prioritized')
      .query({
        priority: 'alta,media',
        status: 'en_atencion',
        categoryId: '1',
        stream: 'peligroso',
        zoneId,
        from: '2026-01-01T00:00:00.000Z',
        to: '2026-02-01T00:00:00.000Z',
        page: '2',
        pageSize: '10',
      })
      .set('Authorization', `Bearer ${municipalToken}`)
      .expect(200);

    const query = reports.listCalls.find(
      (call) =>
        typeof call === 'object' &&
        call !== null &&
        'repoFilter' in call &&
        (call as { repoFilter: { zoneId?: string } }).repoFilter.zoneId === zoneId,
    ) as { repoFilter: Record<string, unknown> } | undefined;
    expect(query?.repoFilter).toMatchObject({
      priorities: ['alta', 'media'],
      statuses: ['en_atencion'],
      categoryId: 1,
      stream: 'peligroso',
      from: '2026-01-01T00:00:00.000Z',
      to: '2026-02-01T00:00:00.000Z',
      page: 2,
      pageSize: 10,
      zoneInfluenceM: 300,
    });
  });

  it('forbids citizens and validates the zone id', async () => {
    const { app, citizenToken, municipalToken } = await buildReportsHarness();

    const forbidden = await request(app)
      .get('/v1/reports/prioritized')
      .set('Authorization', `Bearer ${citizenToken}`)
      .expect(403);
    expect(forbidden.body.code).toBe('FORBIDDEN');

    const invalid = await request(app)
      .get('/v1/reports/prioritized')
      .query({ zoneId: 'not-a-uuid' })
      .set('Authorization', `Bearer ${municipalToken}`)
      .expect(422);
    expect(invalid.body.code).toBe('VALIDATION_ERROR');
  });
});
