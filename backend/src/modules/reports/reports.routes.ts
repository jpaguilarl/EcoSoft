import { Router, type Request } from 'express';
import { z } from 'zod';
import type { AppConfig } from '../../config/env.js';
import { AppError } from '../../lib/http-error.js';
import type { Logger } from '../../lib/logger.js';
import { parseRequest } from '../../lib/validation.js';
import { createRequireAuth, requireRole } from '../auth/middleware.js';
import {
  assertDistrictPoint,
  assertDistrictResource,
  districtContainsResource,
  listMunicipalDistricts,
} from '../municipal/districts.js';
import type { UsersRepository } from '../auth/users.repository.js';
import type { CatalogService } from '../catalog/catalog.service.js';
import type { MediaService, UploadsService } from './media.service.js';
import { assertCapturedAt, type ReportsService } from './reports.service.js';
import {
  ChangeStatusRequestSchema,
  CorrectCategoryRequestSchema,
  CreateReportRequestSchema,
  CreateZoneRequestSchema,
  UpdateZoneRequestSchema,
  UploadRequestSchema,
} from './reports.schemas.js';
import {
  serializeHistoryEntry,
  serializeReportDetail,
  serializeReportSummary,
  type ReportViewer,
} from './serializers.js';
import { decodeMediaKey, contentTypeForKey } from './media-key.js';
import type { BBox } from './types.js';
import type { ZonesService } from '../zones/zones.service.js';
import type { ZoneListFilter } from '../zones/zones.repository.js';

/** D3 HTTP surface, mounted at `/v1` by `createApp`. */
export interface ReportsRouterDeps {
  readonly config: AppConfig;
  readonly logger: Logger;
  readonly users: UsersRepository;
  readonly jwtSecret: string;
  readonly catalog: CatalogService;
  readonly uploads: UploadsService;
  readonly reports: ReportsService;
  readonly zones: ZonesService;
  readonly media: MediaService;
}

const PRIORITY_LEVELS = ['alta', 'media', 'baja'] as const;
const PRIORITIZED_WINDOW_DAYS = 90;
const REPORT_STATUSES = ['pendiente', 'en_atencion', 'resuelto'] as const;
const STORM_STREAMS = [
  'aprovechable',
  'no_aprovechable',
  'organico',
  'peligroso',
  'especial',
] as const;

const ListQuerySchema = z.object({
  bbox: z.string().optional(),
  priority: z.string().optional(),
  status: z.string().optional(),
  categoryId: z.coerce.number().int().positive().optional(),
  stream: z.enum(STORM_STREAMS).optional(),
  from: z.string().datetime({ offset: true }).optional(),
  to: z.string().datetime({ offset: true }).optional(),
  zoneId: z.uuid().optional(),
  mine: z.enum(['true', 'false', '1', '0']).optional(),
  sort: z.enum(['recent', 'priority']).default('recent'),
  page: z.coerce.number().int().min(1).default(1),
  pageSize: z.coerce.number().int().min(1).max(100).default(20),
});

const PrioritizedQuerySchema = ListQuerySchema.extend({
  sort: z.literal('priority').optional(),
});

const ZonesQuerySchema = z.object({
  bbox: z.string().optional(),
  near: z.string().optional(),
  geometry: z.enum(['true', 'false']).optional(),
});

function fieldError(path: string, message: string): AppError {
  return new AppError('VALIDATION_ERROR', 'The request payload or parameters are invalid.', {
    status: 422,
    errors: [{ path, message }],
  });
}

function parseUuid(value: string, path: string): string {
  const parsed = z.uuid().safeParse(value);
  if (!parsed.success) throw fieldError(path, 'must be a UUID');
  return parsed.data;
}

function idParam(req: Request): string {
  const raw = req.params.id;
  const value = Array.isArray(raw) ? (raw[0] ?? '') : (raw ?? '');
  return parseUuid(value, 'id');
}

export function parseBbox(raw: string): BBox {
  const parts = raw.split(',').map((part) => Number(part.trim()));
  if (parts.length !== 4 || parts.some((part) => !Number.isFinite(part))) {
    throw fieldError('bbox', 'must be four comma-separated numbers: minLng,minLat,maxLng,maxLat');
  }
  const [minLng, minLat, maxLng, maxLat] = parts as [number, number, number, number];
  if (minLng < -180 || maxLng > 180 || minLat < -90 || maxLat > 90) {
    throw fieldError('bbox', 'coordinates are outside the valid longitude/latitude ranges');
  }
  if (minLng >= maxLng || minLat >= maxLat) {
    throw fieldError('bbox', 'must satisfy minLng < maxLng and minLat < maxLat');
  }
  return { minLng, minLat, maxLng, maxLat };
}

function parseCsv<T extends string>(
  raw: string | undefined,
  allowed: readonly T[],
  path: string,
): T[] | undefined {
  if (raw === undefined) return undefined;
  const values = raw
    .split(',')
    .map((value) => value.trim())
    .filter((value) => value !== '');
  if (values.length === 0) {
    throw fieldError(path, 'must contain at least one value');
  }
  for (const value of values) {
    if (!(allowed as readonly string[]).includes(value)) {
      throw fieldError(path, `must be a comma-separated subset of ${allowed.join(', ')}`);
    }
  }
  return values as T[];
}

function parseNear(raw: string): NonNullable<ZoneListFilter['near']> {
  const parts = raw.split(',').map((part) => Number(part.trim()));
  if (parts.length !== 3 || parts.some((part) => !Number.isFinite(part))) {
    throw fieldError('near', 'must be lat,lng,radiusM');
  }
  const [latitude, longitude, radiusM] = parts as [number, number, number];
  if (latitude < -90 || latitude > 90 || longitude < -180 || longitude > 180) {
    throw fieldError('near', 'latitude/longitude are outside the valid ranges');
  }
  if (radiusM < 20 || radiusM > 500) {
    throw fieldError('near', 'radiusM must be between 20 and 500');
  }
  return { latitude, longitude, radiusM };
}

function viewerOf(req: Request): ReportViewer {
  const user = req.authUser;
  if (user === undefined) {
    throw new AppError('UNAUTHORIZED', 'Missing bearer token.');
  }
  return { userId: user.id, isMunicipal: user.role !== 'citizen' };
}

function actorId(req: Request): string {
  const user = req.authUser;
  if (user === undefined) {
    throw new AppError('UNAUTHORIZED', 'Missing bearer token.');
  }
  return user.id;
}

function warnIgnoredClassification(req: Request, logger: Logger, source: string): void {
  const body: unknown = req.body;
  if (typeof body !== 'object' || body === null) return;
  const keys = ['typeWeight', 'stream'].filter((key) => key in (body as Record<string, unknown>));
  if (keys.length > 0) {
    logger.warn(
      { userId: req.authUser?.id, ignoredFields: keys, source },
      'client-sent waste classification ignored; the catalog is authoritative',
    );
  }
}

export function createReportsRouter(deps: ReportsRouterDeps): Router {
  const requireAuth = createRequireAuth({ users: deps.users, jwtSecret: deps.jwtSecret });
  const citizen = [requireAuth, requireRole('citizen')];
  const municipal = [requireAuth, requireRole('municipal')];

  const router = Router();

  // -------------------------------------------------------------------------
  // Catalog
  // -------------------------------------------------------------------------

  router.get('/categories', requireAuth, async (_req, res) => {
    res.status(200).json(await deps.catalog.listCategories());
  });

  router.get('/streams', requireAuth, async (_req, res) => {
    res.status(200).json(await deps.catalog.listStreams());
  });

  // -------------------------------------------------------------------------
  // Uploads
  // -------------------------------------------------------------------------

  router.post('/uploads', ...citizen, async (req, res) => {
    const body = parseRequest(UploadRequestSchema, req.body);
    const target = await deps.uploads.create(actorId(req), { contentType: body.contentType });
    res.status(200).json(target);
  });

  // -------------------------------------------------------------------------
  // Reports
  // -------------------------------------------------------------------------

  router.post('/reports', ...citizen, async (req, res) => {
    warnIgnoredClassification(req, deps.logger, 'POST /v1/reports');
    const body = parseRequest(CreateReportRequestSchema, req.body);
    assertCapturedAt(body.capturedAt);

    const outcome = await deps.reports.create(actorId(req), {
      clientUuid: body.clientUuid,
      categoryId: body.categoryId,
      imageKey: body.imageKey,
      latitude: body.latitude,
      longitude: body.longitude,
      ...(body.extentEnd === undefined ? {} : { extentEnd: body.extentEnd }),
      ...(body.accuracyM === undefined ? {} : { accuracyM: body.accuracyM }),
      capturedAt: body.capturedAt,
      severity: body.severity,
      ...(body.notes === undefined ? {} : { notes: body.notes }),
      ...(body.aiLabels === undefined ? {} : { aiLabels: body.aiLabels }),
      ...(body.aiSuggested === undefined ? {} : { aiSuggested: body.aiSuggested }),
    });

    const detail = serializeReportDetail(outcome.report, viewerOf(req), deps.config.priority);
    res.status(outcome.created ? 201 : 200).json(detail);
  });

  router.get('/reports/mine', requireAuth, async (req, res) => {
    const query = parseRequest(ListQuerySchema, req.query);
    const priorities = parseCsv(query.priority, PRIORITY_LEVELS, 'priority');
    const statuses = parseCsv(query.status, REPORT_STATUSES, 'status');
    const bbox = query.bbox === undefined ? undefined : parseBbox(query.bbox);
    const viewer = viewerOf(req);

    const result = await deps.reports.list({
      repoFilter: {
        ...(bbox === undefined ? {} : { bbox }),
        ...(priorities === undefined ? {} : { priorities }),
        ...(statuses === undefined ? {} : { statuses }),
        ...(query.categoryId === undefined ? {} : { categoryId: query.categoryId }),
        ...(query.stream === undefined ? {} : { stream: query.stream }),
        ...(query.from === undefined ? {} : { from: query.from }),
        ...(query.to === undefined ? {} : { to: query.to }),
        mine: true,
        sort: 'recent',
        page: query.page,
        pageSize: query.pageSize,
        viewerId: viewer.userId,
      },
    });

    res.status(200).json({
      items: result.items.map((item) => serializeReportSummary(item, deps.config.priority)),
      page: result.page,
      pageSize: result.pageSize,
      total: result.total,
    });
  });

  router.get('/reports/prioritized', ...municipal, async (req, res) => {
    const query = parseRequest(PrioritizedQuerySchema, req.query);
    const priorities = parseCsv(query.priority, PRIORITY_LEVELS, 'priority');
    const statuses = parseCsv(query.status, REPORT_STATUSES, 'status') ?? [
      'pendiente',
      'en_atencion',
    ];
    const viewer = viewerOf(req);
    // Default window keeps the inbox finite; explicit from/to overrides it.
    const from =
      query.from ??
      new Date(Date.now() - PRIORITIZED_WINDOW_DAYS * 24 * 60 * 60 * 1000).toISOString();
    const repoFilter = {
      ...(priorities === undefined ? {} : { priorities }),
      statuses,
      ...(query.categoryId === undefined ? {} : { categoryId: query.categoryId }),
      ...(query.stream === undefined ? {} : { stream: query.stream }),
      from,
      ...(query.to === undefined ? {} : { to: query.to }),
      ...(query.zoneId === undefined ? {} : { zoneId: query.zoneId }),
      zoneInfluenceM: deps.config.priority.zoneInfluenceM,
      sort: 'priority' as const,
      page: query.page,
      pageSize: query.pageSize,
      viewerId: viewer.userId,
      ...(req.authUser?.municipalDistrictCode === undefined
        ? {}
        : { districtCode: req.authUser.municipalDistrictCode }),
    };

    const [result, counts] = await Promise.all([
      deps.reports.list({ repoFilter }),
      deps.reports.counts(repoFilter),
    ]);

    res.status(200).json({
      items: result.items.map((item) => serializeReportSummary(item, deps.config.priority)),
      counts,
      page: result.page,
      pageSize: result.pageSize,
      total: result.total,
    });
  });

  router.get('/reports', requireAuth, async (req, res) => {
    const query = parseRequest(ListQuerySchema, req.query);
    const priorities = parseCsv(query.priority, PRIORITY_LEVELS, 'priority');
    const statuses = parseCsv(query.status, REPORT_STATUSES, 'status');
    const bbox = query.bbox === undefined ? undefined : parseBbox(query.bbox);
    const viewer = viewerOf(req);
    const mine = query.mine === 'true' || query.mine === '1';

    const result = await deps.reports.list({
      repoFilter: {
        ...(bbox === undefined ? {} : { bbox }),
        ...(priorities === undefined ? {} : { priorities }),
        ...(statuses === undefined ? {} : { statuses }),
        ...(query.categoryId === undefined ? {} : { categoryId: query.categoryId }),
        ...(query.stream === undefined ? {} : { stream: query.stream }),
        ...(query.from === undefined ? {} : { from: query.from }),
        ...(query.to === undefined ? {} : { to: query.to }),
        mine,
        ...(query.zoneId === undefined
          ? {}
          : { zoneId: query.zoneId, zoneInfluenceM: deps.config.priority.zoneInfluenceM }),
        sort: query.sort,
        page: query.page,
        pageSize: query.pageSize,
        viewerId: viewer.userId,
      },
    });

    res.status(200).json({
      items: result.items.map((item) => serializeReportSummary(item, deps.config.priority)),
      page: result.page,
      pageSize: result.pageSize,
      total: result.total,
    });
  });

  router.get('/reports/:id/history', requireAuth, async (req, res) => {
    const id = idParam(req);
    await assertDistrictResource(req.authUser?.municipalDistrictCode, 'report', id);
    const history = await deps.reports.getHistory(id, viewerOf(req));
    res.status(200).json(history.map(serializeHistoryEntry));
  });

  router.get('/reports/:id', requireAuth, async (req, res) => {
    const id = idParam(req);
    const viewer = viewerOf(req);
    const report = await deps.reports.get(id);
    const inDistrict = await districtContainsResource(
      req.authUser?.municipalDistrictCode,
      'report',
      id,
    );
    const detailViewer = inDistrict ? viewer : { ...viewer, isMunicipal: false };
    const detail = serializeReportDetail(report, detailViewer, deps.config.priority);

    if (detailViewer.isMunicipal || viewer.userId === report.userId) {
      const history = await deps.reports.getHistory(id, detailViewer);
      res.status(200).json({
        ...detail,
        statusHistory: history.map(serializeHistoryEntry),
      });
      return;
    }
    res.status(200).json(detail);
  });

  router.patch('/reports/:id/category', ...citizen, async (req, res) => {
    const id = idParam(req);
    const body = parseRequest(CorrectCategoryRequestSchema, req.body);
    const viewer = viewerOf(req);
    const outcome = await deps.reports.correctCategory(id, viewer.userId, body);
    res.status(200).json({
      ...serializeReportDetail(outcome.report, viewer, deps.config.priority),
      statusHistory: outcome.history.map(serializeHistoryEntry),
    });
  });

  router.patch('/reports/:id/status', ...municipal, async (req, res) => {
    const id = idParam(req);
    const body = parseRequest(ChangeStatusRequestSchema, req.body);
    const viewer = viewerOf(req);
    await assertDistrictResource(req.authUser?.municipalDistrictCode, 'report', id);
    const outcome = await deps.reports.changeStatus(id, viewer.userId, {
      status: body.status,
      ...(body.expectedStatus === undefined ? {} : { expectedStatus: body.expectedStatus }),
      ...(body.note === undefined ? {} : { note: body.note }),
    });

    res.status(200).json({
      ...serializeReportDetail(outcome.report, viewer, deps.config.priority),
      statusHistory: outcome.history.map(serializeHistoryEntry),
    });
  });

  // -------------------------------------------------------------------------
  // Zones
  // -------------------------------------------------------------------------

  router.get('/municipal-districts', ...municipal, async (req, res) => {
    res.status(200).json(await listMunicipalDistricts(req.authUser?.municipalDistrictCode));
  });

  router.get('/zones', requireAuth, async (req, res) => {
    const query = parseRequest(ZonesQuerySchema, req.query);
    const bbox = query.bbox === undefined ? undefined : parseBbox(query.bbox);
    const near = query.near === undefined ? undefined : parseNear(query.near);
    res.status(200).json(
      await deps.zones.list({
        ...(bbox === undefined ? {} : { bbox }),
        ...(near === undefined ? {} : { near }),
        ...(query.geometry === 'false' ? { includeGeometry: false } : {}),
      }),
    );
  });

  router.post('/zones', requireAuth, requireRole('municipal'), async (req, res) => {
    const startedAt = Date.now();
    if (typeof req.body === 'object' && req.body !== null && 'weight' in req.body) {
      deps.logger.warn(
        { userId: req.authUser?.id },
        'client-sent zone weight ignored; the server derives it from the type',
      );
    }
    const body = parseRequest(CreateZoneRequestSchema, req.body);
    await assertDistrictPoint(
      req.authUser?.municipalDistrictCode,
      body.center.latitude,
      body.center.longitude,
    );
    const zone = await deps.zones.create(actorId(req), {
      name: body.name,
      type: body.type,
      latitude: body.center.latitude,
      longitude: body.center.longitude,
      radiusM: body.radiusM,
    });
    deps.logger.info({ zoneId: zone.id, durationMs: Date.now() - startedAt }, 'zone created');
    res.status(201).json(zone);
  });

  router.patch('/zones/:id', requireAuth, requireRole('municipal'), async (req, res) => {
    const startedAt = Date.now();
    const id = idParam(req);
    const body = parseRequest(UpdateZoneRequestSchema, req.body);
    if (
      body.name === undefined &&
      body.type === undefined &&
      body.center === undefined &&
      body.radiusM === undefined
    ) {
      throw fieldError('body', 'at least one of name, type, center or radiusM is required');
    }
    const district = req.authUser?.municipalDistrictCode;
    await assertDistrictResource(district, 'zone', id);
    if (body.center !== undefined) {
      await assertDistrictPoint(district, body.center.latitude, body.center.longitude);
    }
    const zone = await deps.zones.update(id, {
      ...(body.name === undefined ? {} : { name: body.name }),
      ...(body.type === undefined ? {} : { type: body.type }),
      ...(body.center === undefined
        ? {}
        : { latitude: body.center.latitude, longitude: body.center.longitude }),
      ...(body.radiusM === undefined ? {} : { radiusM: body.radiusM }),
    });
    deps.logger.info({ zoneId: id, durationMs: Date.now() - startedAt }, 'zone updated');
    res.status(200).json(zone);
  });

  router.delete('/zones/:id', requireAuth, requireRole('municipal'), async (req, res) => {
    const startedAt = Date.now();
    const id = idParam(req);
    await assertDistrictResource(req.authUser?.municipalDistrictCode, 'zone', id);
    const zone = await deps.zones.remove(id);
    deps.logger.info({ zoneId: id, durationMs: Date.now() - startedAt }, 'zone soft-deleted');
    res.status(200).json(zone);
  });

  // -------------------------------------------------------------------------
  // Media proxy
  // -------------------------------------------------------------------------

  router.get(/^\/media\/(.+)$/, requireAuth, async (req, res, next) => {
    const match = /^\/media\/(.+)$/.exec(req.path);
    if (match === null || match[1] === undefined) {
      next(new AppError('INVALID_IMAGE_KEY', 'The media key is not valid.'));
      return;
    }
    const key = decodeMediaKey(match[1]);
    const object = await deps.media.open(key);
    if (object === null) {
      throw new AppError('IMAGE_NOT_FOUND', 'The requested image does not exist.');
    }

    const etag = object.etag.startsWith('"') ? object.etag : `"${object.etag}"`;
    res.setHeader('Content-Type', object.contentType || contentTypeForKey(key));
    res.setHeader('Content-Length', String(object.contentLength));
    res.setHeader('ETag', etag);
    res.setHeader('Cache-Control', 'private, max-age=86400');

    object.stream.on('error', (error: unknown) => {
      next(error);
    });
    object.stream.pipe(res);
  });

  return router;
}
