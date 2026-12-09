import { randomUUID } from 'node:crypto';
import { Router } from 'express';
import { createApp } from '../../src/app.js';
import { AppError } from '../../src/lib/http-error.js';
import { silentLogger } from '../../src/lib/logger.js';
import type { AppConfig } from '../../src/config/env.js';
import { signAccessToken } from '../../src/modules/auth/jwt.js';
import type {
  CreateGoogleUserInput,
  CreateLocalUserInput,
  UserRow,
  UsersRepository,
} from '../../src/modules/auth/users.repository.js';
import type { CatalogService } from '../../src/modules/catalog/catalog.service.js';
import type { MediaService, UploadsService } from '../../src/modules/reports/media.service.js';
import type {
  CreateReportInput,
  CreateReportResult,
  ReportsService,
} from '../../src/modules/reports/reports.service.js';
import type { CategoryResponse, StreamResponse } from '../../src/modules/reports/serializers.js';
import type {
  CategoryRecord,
  HistoryRecord,
  ReportRecord,
  ReportStatus,
} from '../../src/modules/reports/types.js';
import type { PriorityBreakdown } from '../../src/modules/priority/priority.service.js';
import type { UploadTarget } from '../../src/modules/reports/storage.service.js';
import type { ZonesService } from '../../src/modules/zones/zones.service.js';
import type { ZoneRecord } from '../../src/modules/reports/types.js';
import { buildTestConfig } from './config.js';

/** Shared hermetic fixtures for the D3 HTTP suites (no DB, no network). */

export const CITIZEN_ID = '7c9e6679-7425-40de-944b-e07fc1f90ae7';
export const MUNICIPAL_ID = 'c9a1d0f2-9c2b-4f15-8f5a-2b1a3c4d5e6f';
const ADMIN_ID = '10000000-0000-4000-8000-000000000099';
export const OTHER_CITIZEN_ID = '1f0a5d3c-2b4e-4a6f-9c8d-7e6f5a4b3c2d';

export class FakeUsersRepository implements UsersRepository {
  private readonly byId = new Map<string, UserRow>();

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
    this.byId.set(full.id, full);
    return full;
  }

  async findByEmail(email: string): Promise<UserRow | null> {
    for (const row of this.byId.values()) {
      if (row.email.toLowerCase() === email.trim().toLowerCase()) return row;
    }
    return null;
  }

  async findByGoogleSub(sub: string): Promise<UserRow | null> {
    for (const row of this.byId.values()) if (row.googleSub === sub) return row;
    return null;
  }

  async findById(id: string): Promise<UserRow | null> {
    return this.byId.get(id) ?? null;
  }

  async createLocal(input: CreateLocalUserInput): Promise<UserRow> {
    return this.add({
      email: input.email,
      displayName: input.displayName,
      passwordHash: input.passwordHash,
    });
  }

  async createGoogle(input: CreateGoogleUserInput): Promise<UserRow> {
    return this.add({
      email: input.email,
      displayName: input.displayName,
      googleSub: input.sub,
    });
  }

  async updatePasswordHash(id: string, passwordHash: string): Promise<void> {
    const row = this.byId.get(id);
    if (row !== undefined) this.byId.set(id, { ...row, passwordHash });
  }

  async updateDisplayName(id: string, displayName: string): Promise<UserRow> {
    const row = this.byId.get(id);
    if (row === undefined) throw new Error('unknown user');
    const updated = { ...row, displayName };
    this.byId.set(id, updated);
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

export const SAMPLE_BREAKDOWN: PriorityBreakdown = {
  configVersion: 2,
  type: { categorySlug: 'peligrosos', stream: 'peligroso', value: 100, weight: 0.25 },
  severity: { value: 3, score: 100, weight: 0.35 },
  proximity: {
    score: 54,
    weight: 0.25,
    zoneId: 'zone-1',
    zoneName: 'Colegio San José',
    zoneType: 'colegio',
    distanceM: 200,
  },
  frequency: { activeReports: 3, score: 50, weight: 0.15 },
  total: 81,
  scoreBeforeFloor: 81,
  level: 'alta',
  appliedFloor: false,
};

export function sampleCategory(overrides: Partial<CategoryRecord> = {}): CategoryRecord {
  return {
    id: 1,
    slug: 'peligrosos',
    name: 'Residuos peligrosos',
    description: 'Residuos con riesgo.',
    examples: ['Pilas', 'Lámparas'],
    stream: {
      code: 'peligroso',
      name: 'Peligrosos',
      color: 'rojo',
      colorToken: 'stream-red',
      description: 'Riesgo',
      examples: ['Pilas'],
    },
    iconKey: 'warning',
    defaultSeverity: 3,
    typeWeight: 100,
    handlingNote: 'Llévalo a un punto de acopio.',
    sortOrder: 1,
    isActive: true,
    ...overrides,
  };
}

export function sampleReport(overrides: Partial<ReportRecord> = {}): ReportRecord {
  const now = new Date('2026-11-29T21:00:00.000Z');
  return {
    id: '8f14e45f-ea2b-4b7e-9c1a-2f3d4e5f6a7b',
    userId: CITIZEN_ID,
    clientUuid: '11111111-1111-4111-8111-111111111111',
    category: sampleCategory(),
    imageKey: `reports/${CITIZEN_ID}/foto.jpg`,
    thumbKey: `reports/${CITIZEN_ID}/foto_thumb.jpg`,
    imageWidth: 1200,
    imageHeight: 900,
    imageBytes: 123_456,
    latitude: 4.71104,
    longitude: -74.07209,
    accuracyM: 8.5,
    capturedAt: now,
    severity: 3,
    notes: 'Frente al parque, lleva tres días.',
    aiLabels: [{ text: 'Debris', confidence: 0.87 }],
    aiSuggested: true,
    status: 'pendiente',
    priorityScore: 81,
    priorityLevel: 'alta',
    priorityBreakdown: SAMPLE_BREAKDOWN,
    cluster: {
      id: 'cluster-1',
      centroid: { latitude: 4.711, longitude: -74.072 },
      radiusM: 75,
      reportCount: 3,
      activeCount: 3,
      firstSeenAt: now,
      lastSeenAt: now,
    },
    distanceToNearestZoneM: 54.2,
    createdAt: now,
    updatedAt: now,
    resolvedAt: null,
    ...overrides,
  };
}

export class FakeCatalogService implements CatalogService {
  categories: CategoryResponse[] = [
    {
      id: 1,
      slug: 'peligrosos',
      name: 'Residuos peligrosos',
      description: 'Residuos con riesgo.',
      examples: ['Pilas'],
      stream: { code: 'peligroso', name: 'Peligrosos', color: 'rojo', colorToken: 'stream-red' },
      iconKey: 'warning',
      defaultSeverity: 3,
      typeWeight: 100,
      referencePriority: 'alta',
      handlingNote: 'Llévalo a un punto de acopio.',
    },
  ];
  streams: StreamResponse[] = [
    {
      code: 'peligroso',
      name: 'Peligrosos',
      color: 'rojo',
      colorToken: 'stream-red',
      description: 'Riesgo',
      examples: ['Pilas'],
    },
  ];

  async listCategories(): Promise<CategoryResponse[]> {
    return this.categories;
  }

  async listStreams(): Promise<StreamResponse[]> {
    return this.streams;
  }
}

export class FakeUploadsService implements UploadsService {
  calls: { userId: string; contentType: string }[] = [];

  async create(userId: string, input: { contentType: string }): Promise<UploadTarget> {
    this.calls.push({ userId, contentType: input.contentType });
    return {
      key: `reports/${userId}/11111111-1111-4111-8111-111111111111.jpg`,
      uploadUrl: 'http://localhost:9000/ecosoft-test/reports/x.jpg?signature=abc',
      method: 'PUT',
      headers: { 'Content-Type': input.contentType },
      expiresAt: '2026-11-29T21:15:00.000Z',
    };
  }
}

export class FakeReportsService implements ReportsService {
  createCalls: { userId: string; input: CreateReportInput }[] = [];
  createImpl?: (userId: string, input: CreateReportInput) => Promise<CreateReportResult>;
  listCalls: unknown[] = [];
  listImpl?: ReportsService['list'];
  getImpl?: ReportsService['get'];
  historyImpl?: ReportsService['getHistory'];
  changeStatusImpl?: ReportsService['changeStatus'];
  existing = new Map<string, ReportRecord>();
  nextCreated = true;

  async create(userId: string, input: CreateReportInput): Promise<CreateReportResult> {
    this.createCalls.push({ userId, input });
    if (this.createImpl !== undefined) return this.createImpl(userId, input);
    const key = `${userId}:${input.clientUuid}`;
    const previous = this.existing.get(key);
    if (previous !== undefined) return { report: previous, created: false };
    const report = sampleReport({
      userId,
      clientUuid: input.clientUuid,
      id: randomUUID(),
    });
    if (this.nextCreated) this.existing.set(key, report);
    return { report, created: true };
  }

  async list(query: Parameters<ReportsService['list']>[0]): ReturnType<ReportsService['list']> {
    this.listCalls.push(query);
    if (this.listImpl !== undefined) return this.listImpl(query);
    return { items: [sampleReport()], page: 1, pageSize: 20, total: 1 };
  }

  async counts(
    filter: Parameters<ReportsService['counts']>[0],
  ): ReturnType<ReportsService['counts']> {
    this.listCalls.push({ counts: filter });
    return {
      byPriority: { alta: 1, media: 0, baja: 0 },
      byStatus: { pendiente: 1, en_atencion: 0, resuelto: 0 },
    };
  }

  async get(id: string): Promise<ReportRecord> {
    if (this.getImpl !== undefined) return this.getImpl(id);
    return sampleReport({ id });
  }

  async getHistory(
    id: string,
    viewer: Parameters<ReportsService['getHistory']>[1],
  ): Promise<HistoryRecord[]> {
    if (this.historyImpl !== undefined) return this.historyImpl(id, viewer);
    return [
      {
        id: '1',
        reportId: id,
        fromStatus: null,
        toStatus: 'pendiente',
        changedBy: viewer.userId,
        note: null,
        createdAt: new Date('2026-11-29T21:00:00.000Z'),
      },
    ];
  }

  async changeStatus(
    id: string,
    actorId: string,
    input: Parameters<ReportsService['changeStatus']>[2],
  ): ReturnType<ReportsService['changeStatus']> {
    if (this.changeStatusImpl !== undefined) return this.changeStatusImpl(id, actorId, input);
    const report = sampleReport({ id, status: input.status as ReportStatus });
    return {
      report,
      history: [
        {
          id: '2',
          reportId: id,
          fromStatus: 'pendiente',
          toStatus: input.status,
          changedBy: actorId,
          note: input.note ?? null,
          createdAt: new Date('2026-11-29T21:05:00.000Z'),
        },
      ],
    };
  }
}

export function sampleZone(overrides: Partial<ZoneRecord> = {}): ZoneRecord {
  const now = new Date('2026-11-29T21:00:00.000Z');
  return {
    id: '11111111-2222-4333-8444-555555555555',
    name: 'Colegio San José',
    type: 'colegio',
    latitude: 4.7105,
    longitude: -74.073,
    radiusM: 80,
    weight: 0.9,
    isActive: true,
    createdBy: MUNICIPAL_ID,
    createdAt: now,
    updatedAt: now,
    ...overrides,
  };
}

export class FakeZonesService implements ZonesService {
  createCalls: unknown[] = [];
  updateCalls: unknown[] = [];
  removeCalls: string[] = [];
  listCalls: unknown[] = [];

  async list(filter: unknown): ReturnType<ZonesService['list']> {
    this.listCalls.push(filter);
    return [
      {
        id: sampleZone().id,
        name: sampleZone().name,
        type: sampleZone().type,
        center: { latitude: sampleZone().latitude, longitude: sampleZone().longitude },
        radiusM: 80,
        weight: 0.9,
        isActive: true,
        createdAt: '2026-11-29T21:00:00.000Z',
        updatedAt: '2026-11-29T21:00:00.000Z',
      },
    ];
  }

  async create(_actorId: string, input: unknown): ReturnType<ZonesService['create']> {
    this.createCalls.push(input);
    return {
      id: sampleZone().id,
      name: 'Nueva zona',
      type: 'colegio',
      center: { latitude: 4.71, longitude: -74.07 },
      radiusM: 80,
      weight: 0.9,
      isActive: true,
      createdAt: '2026-11-29T21:00:00.000Z',
      updatedAt: '2026-11-29T21:00:00.000Z',
      recompute: { queued: true, estimatedReports: 12 },
    };
  }

  async update(_id: string, input: unknown): ReturnType<ZonesService['update']> {
    this.updateCalls.push(input);
    return {
      id: sampleZone().id,
      name: 'Actualizada',
      type: 'cuerpo_agua',
      center: { latitude: 4.71, longitude: -74.07 },
      radiusM: 100,
      weight: 1,
      isActive: true,
      createdAt: '2026-11-29T21:00:00.000Z',
      updatedAt: '2026-11-29T21:00:00.000Z',
      recompute: { queued: true, estimatedReports: 3 },
    };
  }

  async remove(id: string): ReturnType<ZonesService['remove']> {
    this.removeCalls.push(id);
    return {
      id,
      name: 'Eliminada',
      type: 'colegio',
      center: { latitude: 4.71, longitude: -74.07 },
      radiusM: 80,
      weight: 0.9,
      isActive: false,
      createdAt: '2026-11-29T21:00:00.000Z',
      updatedAt: '2026-11-29T21:00:00.000Z',
      recompute: { queued: true, estimatedReports: 10 },
    };
  }
}

export class FakeMediaService implements MediaService {
  openImpl?: MediaService['open'];

  async open(key: string): ReturnType<MediaService['open']> {
    if (this.openImpl !== undefined) return this.openImpl(key);
    return null;
  }
}

export interface ReportsHarness {
  readonly app: ReturnType<typeof createApp>;
  readonly config: AppConfig;
  readonly users: FakeUsersRepository;
  readonly catalog: FakeCatalogService;
  readonly uploads: FakeUploadsService;
  readonly reports: FakeReportsService;
  readonly zones: FakeZonesService;
  readonly media: FakeMediaService;
  readonly citizenToken: string;
  readonly municipalToken: string;
  readonly adminToken: string;
  readonly otherCitizenToken: string;
}

export async function buildReportsHarness(
  config: AppConfig = buildTestConfig(),
): Promise<ReportsHarness> {
  const users = new FakeUsersRepository();
  users.add({
    id: CITIZEN_ID,
    email: 'test@ecosoft.local',
    displayName: 'Ciudadano',
    role: 'citizen',
  });
  users.add({
    id: MUNICIPAL_ID,
    email: 'entidad@ecosoft.local',
    displayName: 'Entidad',
    role: 'municipal',
  });
  users.add({
    id: OTHER_CITIZEN_ID,
    email: 'otro@ecosoft.local',
    displayName: 'Otro',
    role: 'citizen',
  });
  users.add({
    id: ADMIN_ID,
    email: 'admin@ecosoft.local',
    displayName: 'Administración',
    role: 'admin',
  });

  const catalog = new FakeCatalogService();
  const uploads = new FakeUploadsService();
  const reports = new FakeReportsService();
  const zones = new FakeZonesService();
  const media = new FakeMediaService();

  const app = createApp({
    config,
    logger: silentLogger(),
    checkDatabase: async () => ({ ok: true, latencyMs: 1 }),
    checkStorage: async () => ({ ok: true, latencyMs: 1 }),
    auth: { users, authRouter: Router() },
    reports: { catalog, uploads, reports, zones, media },
  });

  const [citizenToken, municipalToken, otherCitizenToken, adminToken] = await Promise.all([
    signAccessToken({ userId: CITIZEN_ID, role: 'citizen' }, config.jwtSecret),
    signAccessToken({ userId: MUNICIPAL_ID, role: 'municipal' }, config.jwtSecret),
    signAccessToken({ userId: OTHER_CITIZEN_ID, role: 'citizen' }, config.jwtSecret),
    signAccessToken({ userId: ADMIN_ID, role: 'admin' }, config.jwtSecret),
  ]);

  return {
    app,
    config,
    users,
    catalog,
    uploads,
    reports,
    zones,
    media,
    citizenToken,
    municipalToken,
    adminToken,
    otherCitizenToken,
  };
}

/** Records the problem shape a fake should throw for an error path. */
export function problem(
  code: ConstructorParameters<typeof AppError>[0],
  status?: number,
): AppError {
  return new AppError(code, 'fixture error', status === undefined ? {} : { status });
}
