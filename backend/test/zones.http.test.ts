import request from 'supertest';
import { describe, expect, it } from 'vitest';
import { DEFAULT_PRIORITY_CONFIG } from '../src/modules/priority/priority.config.js';
import type {
  CreateZoneInput,
  ZoneMutation,
  ZonesRepository,
} from '../src/modules/zones/zones.repository.js';
import { createZonesService } from '../src/modules/zones/zones.service.js';
import { buildReportsHarness, sampleZone } from './fixtures/reports.js';

describe('zone weight derivation', () => {
  it.each([
    ['colegio', 0.9],
    ['cuerpo_agua', 1],
    ['centro_salud', 0.8],
    ['otro', 0.6],
  ] as const)('%s → weight %s (server-owned)', async (type, expected) => {
    const calls: CreateZoneInput[] = [];
    const repository: ZonesRepository = {
      async list() {
        return [];
      },
      async get() {
        return null;
      },
      async create(input: CreateZoneInput): Promise<ZoneMutation> {
        calls.push(input);
        return { zone: sampleZone({ type, weight: input.weight }) };
      },
      async update() {
        return { zone: sampleZone() };
      },
      async softDelete() {
        return { zone: sampleZone() };
      },
    };
    const service = createZonesService(DEFAULT_PRIORITY_CONFIG, repository);
    const response = await service.create('actor-id', {
      name: 'Zona sensible',
      type,
      latitude: 4.71,
      longitude: -74.07,
      radiusM: 80,
    });
    expect(calls[0]?.weight).toBe(expected);
    expect(response.weight).toBe(expected);
    expect(response.recompute).toBeUndefined();
  });
});

describe('POST /v1/zones', () => {
  it('derives the weight and ignores a client-provided weight', async () => {
    const { app, adminToken, zones } = await buildReportsHarness();
    const response = await request(app)
      .post('/v1/zones')
      .set('Authorization', `Bearer ${adminToken}`)
      .send({
        name: 'Colegio San José',
        type: 'colegio',
        center: { latitude: 4.7105, longitude: -74.073 },
        radiusM: 80,
        weight: 0.1,
      })
      .expect(201);

    expect(response.body.weight).toBe(0.9);
    const call = zones.createCalls[0] as Record<string, unknown>;
    expect(call).not.toHaveProperty('weight');
    expect(call).toMatchObject({
      name: 'Colegio San José',
      type: 'colegio',
      latitude: 4.7105,
      longitude: -74.073,
      radiusM: 80,
    });
  });

  it('returns the queued recomputation with its estimate', async () => {
    const { app, adminToken } = await buildReportsHarness();
    const response = await request(app)
      .post('/v1/zones')
      .set('Authorization', `Bearer ${adminToken}`)
      .send({
        name: 'Humedal',
        type: 'cuerpo_agua',
        center: { latitude: 4.7, longitude: -74.08 },
        radiusM: 150,
      })
      .expect(201);
    expect(response.body.recompute).toEqual({ queued: true, estimatedReports: 12 });
    expect(response.body).toHaveProperty('isActive', true);
  });

  it('validates name, radius and coordinates', async () => {
    const { app, adminToken } = await buildReportsHarness();
    const base = {
      name: 'Zona válida',
      type: 'colegio',
      center: { latitude: 4.7, longitude: -74.07 },
      radiusM: 80,
    };
    const cases = [
      { name: 'ab' },
      { name: 'x'.repeat(81) },
      { radiusM: 19 },
      { radiusM: 501 },
      { center: { latitude: 91, longitude: -74 } },
      { center: { latitude: 4.7, longitude: 181 } },
      { type: 'iglesia' },
    ];
    for (const override of cases) {
      await request(app)
        .post('/v1/zones')
        .set('Authorization', `Bearer ${adminToken}`)
        .send({ ...base, ...override })
        .expect(422);
    }
  });
});

describe('GET /v1/zones', () => {
  it('accepts bbox and near filters', async () => {
    const { app, citizenToken, zones } = await buildReportsHarness();
    await request(app)
      .get('/v1/zones?bbox=-74.1,4.6,-74.0,4.8')
      .set('Authorization', `Bearer ${citizenToken}`)
      .expect(200);
    await request(app)
      .get('/v1/zones?near=4.71,-74.07,300')
      .set('Authorization', `Bearer ${citizenToken}`)
      .expect(200);
    expect(zones.listCalls).toHaveLength(2);
  });

  it('validates bbox and near parameters', async () => {
    const { app, citizenToken } = await buildReportsHarness();
    for (const query of [
      'bbox=1,2,3',
      'bbox=-74.0,4.6,-74.1,4.8',
      'near=4.71,-74.07',
      'near=91,-74.07,300',
      'near=4.71,-74.07,10',
      'near=4.71,-74.07,501',
    ]) {
      await request(app)
        .get(`/v1/zones?${query}`)
        .set('Authorization', `Bearer ${citizenToken}`)
        .expect(422);
    }
  });
});

describe('PATCH/DELETE /v1/zones/{id}', () => {
  it('rejects empty patches', async () => {
    const { app, adminToken } = await buildReportsHarness();
    await request(app)
      .patch(`/v1/zones/${sampleZone().id}`)
      .set('Authorization', `Bearer ${adminToken}`)
      .send({ unrelated: true })
      .expect(422);
  });

  it('returns the recomputation when geometry or type changes', async () => {
    const { app, adminToken, zones } = await buildReportsHarness();
    const response = await request(app)
      .patch(`/v1/zones/${sampleZone().id}`)
      .set('Authorization', `Bearer ${adminToken}`)
      .send({ type: 'cuerpo_agua', radiusM: 100 })
      .expect(200);
    expect(response.body.recompute).toEqual({ queued: true, estimatedReports: 3 });
    const call = zones.updateCalls[0] as Record<string, unknown>;
    expect(call).toMatchObject({ type: 'cuerpo_agua', radiusM: 100 });
    expect(call).not.toHaveProperty('weight');
  });

  it('soft-deletes and queues recomputation', async () => {
    const { app, adminToken, zones } = await buildReportsHarness();
    const response = await request(app)
      .delete(`/v1/zones/${sampleZone().id}`)
      .set('Authorization', `Bearer ${adminToken}`)
      .expect(200);
    expect(response.body.isActive).toBe(false);
    expect(response.body.recompute).toEqual({ queued: true, estimatedReports: 10 });
    expect(zones.removeCalls).toEqual([sampleZone().id]);
  });
});
