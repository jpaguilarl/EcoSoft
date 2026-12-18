import { z } from 'zod';
import { problem500, problemContent, registry } from '../openapi/registry.js';

/**
 * OpenAPI schemas and paths for D3 (catalog, reports, zones and media).
 *
 * The same Zod objects validate request bodies in `reports.routes.ts`, so the
 * document cannot drift from the API. List-query parameters are validated by
 * dedicated helpers because comma-separated enums do not map 1:1 to OpenAPI.
 */

export const StreamResponseSchema = registry.register(
  'Stream',
  z
    .object({
      code: z.enum(['aprovechable', 'no_aprovechable', 'organico', 'peligroso', 'especial']),
      name: z.string().openapi({ example: 'Peligrosos' }),
      color: z.string().openapi({ example: 'rojo' }),
      colorToken: z.string().openapi({ example: 'stream-red' }),
      description: z.string(),
      examples: z.array(z.string()),
    })
    .openapi({
      description:
        'Normative segregation stream (DL 1278 / NTP 900.058:2019). `especial` intentionally has no NTP color: neutral token `stream-special`.',
    }),
);

const CategoryStreamSchema = z.object({
  code: z.string().openapi({ example: 'peligroso' }),
  name: z.string().openapi({ example: 'Peligrosos' }),
  color: z.string().openapi({ example: 'rojo' }),
  colorToken: z.string().openapi({ example: 'stream-red' }),
});

export const CategorySchema = registry.register(
  'Category',
  z.object({
    id: z.number().int().openapi({ example: 1 }),
    slug: z.string().openapi({ example: 'peligrosos' }),
    name: z.string().openapi({ example: 'Residuos peligrosos' }),
    description: z.string(),
    examples: z.array(z.string()),
    stream: CategoryStreamSchema,
    iconKey: z.string().openapi({ example: 'warning' }),
    defaultSeverity: z.number().int().min(1).max(3).openapi({ example: 3 }),
    typeWeight: z.number().int().min(0).max(100).openapi({ example: 100 }),
    referencePriority: z.enum(['alta', 'media', 'baja']).openapi({ example: 'alta' }),
    handlingNote: z.string().nullable(),
  }),
);

export const UploadRequestSchema = registry.register(
  'UploadRequest',
  z.object({
    contentType: z.enum(['image/jpeg', 'image/png', 'image/webp']),
    sizeBytes: z
      .number()
      .int()
      .positive()
      .max(8 * 1024 * 1024),
  }),
);

export const UploadResponseSchema = registry.register(
  'UploadResponse',
  z.object({
    key: z.string().openapi({ example: 'reports/7c9e6679-7425-40de-944b-e07fc1f90ae7/foto.jpg' }),
    uploadUrl: z.url(),
    method: z.literal('PUT'),
    headers: z.record(z.string(), z.string()),
    expiresAt: z.string().datetime({ offset: true }),
  }),
);

export const AiLabelSchema = registry.register(
  'AiLabel',
  z.object({
    text: z.string().min(1).max(120).openapi({ example: 'Debris' }),
    confidence: z.number().min(0).max(1).openapi({ example: 0.87 }),
  }),
);

const CoordinatesSchema = z.object({
  latitude: z.number().min(-90).max(90),
  longitude: z.number().min(-180).max(180),
});

export const CreateReportRequestSchema = registry.register(
  'CreateReportRequest',
  z
    .object({
      clientUuid: z.uuid(),
      categoryId: z.number().int().positive().max(32_767),
      imageKey: z.string().min(1).max(512),
      latitude: z.number().min(-90).max(90).openapi({ example: 4.71104 }),
      longitude: z.number().min(-180).max(180).openapi({ example: -74.07209 }),
      accuracyM: z.number().min(0).max(100_000).optional(),
      extentEnd: CoordinatesSchema.optional(),
      capturedAt: z.string().datetime({ offset: true }),
      severity: z.number().int().min(1).max(3),
      notes: z.string().max(280).optional(),
      aiLabels: z.array(AiLabelSchema).max(10).optional(),
      aiSuggested: z.boolean().optional(),
    })
    .passthrough()
    .openapi({
      description:
        'Creation payload. `typeWeight` and `stream` are NOT accepted as authoritative values: they are ignored (and logged) because the server reads them from the catalog. `capturedAt` must be within the last 30 days and at most 5 minutes in the future.',
    }),
);

const LocationSchema = z.object({
  latitude: z.number(),
  longitude: z.number(),
  accuracyM: z.number().nullable(),
  extentEnd: CoordinatesSchema.optional(),
});

const PrioritySchema = z.object({
  score: z.number().openapi({ example: 81 }),
  level: z.enum(['alta', 'media', 'baja']),
  breakdown: z.object({
    configVersion: z.number().int(),
    type: z.object({
      categorySlug: z.string(),
      stream: z.string(),
      value: z.number(),
      weight: z.number(),
    }),
    severity: z.object({ value: z.number(), score: z.number(), weight: z.number() }),
    proximity: z.object({
      score: z.number(),
      weight: z.number(),
      zoneId: z.string().optional(),
      zoneName: z.string().optional(),
      zoneType: z.string().optional(),
      distanceM: z.number().optional(),
    }),
    frequency: z.object({
      activeReports: z.number().int(),
      score: z.number(),
      weight: z.number(),
    }),
    total: z.number(),
    scoreBeforeFloor: z.number(),
    level: z.enum(['alta', 'media', 'baja']),
    appliedFloor: z.boolean(),
  }),
  appliedFloor: z.boolean(),
});

const NearestZoneSchema = z.object({
  id: z.uuid(),
  name: z.string(),
  type: z.string(),
  distanceToEdgeM: z.number().nullable(),
});

const RecurrenceSchema = z.object({
  clusterId: z.uuid().nullable(),
  activeCount: z.number().int().min(0),
  windowDays: z.number().int().positive(),
});

const CategorySummarySchema = z.object({
  id: z.number().int(),
  slug: z.string(),
  name: z.string(),
  iconKey: z.string(),
  stream: CategoryStreamSchema,
});

export const ReportSummarySchema = registry.register(
  'ReportSummary',
  z
    .object({
      id: z.uuid(),
      thumbUrl: z.string().openapi({ example: '/v1/media/reports/…/foto_thumb.jpg' }),
      category: CategorySummarySchema,
      priority: PrioritySchema,
      status: z.enum(['pendiente', 'en_atencion', 'resuelto']),
      location: LocationSchema,
      capturedAt: z.string().datetime({ offset: true }),
      recurrence: RecurrenceSchema,
      distanceToNearestZoneM: z.number().nullable(),
      nearestZone: NearestZoneSchema.nullable(),
    })
    .openapi({
      description:
        'Map/list projection. Never includes citizen identity, notes, AI labels or the client UUID.',
    }),
);

export const HistoryEntrySchema = registry.register(
  'ReportHistoryEntry',
  z.object({
    id: z.string(),
    fromStatus: z.string().nullable(),
    toStatus: z.enum(['pendiente', 'en_atencion', 'resuelto']),
    changedBy: z.uuid(),
    note: z.string().nullable(),
    categoryChange: z
      .object({
        previousCategory: z.object({ id: z.number().int(), name: z.string() }),
        newCategory: z.object({ id: z.number().int(), name: z.string() }),
        previousPriorityScore: z.number(),
        newPriorityScore: z.number(),
      })
      .optional(),
    createdAt: z.string().datetime({ offset: true }),
  }),
);

export const ReportDetailSchema = registry.register(
  'ReportDetail',
  ReportSummarySchema.extend({
    clientUuid: z.uuid(),
    imageUrl: z.string(),
    severity: z.number().int().min(1).max(3),
    aiLabels: z.array(AiLabelSchema),
    aiSuggested: z.boolean(),
    canEditCategory: z.boolean(),
    notes: z.string().optional().openapi({
      description: 'Present only for the owner or a municipal entity.',
    }),
    cluster: z
      .object({
        id: z.uuid(),
        centroid: z.object({ latitude: z.number(), longitude: z.number() }),
        radiusM: z.number().int(),
        reportCount: z.number().int(),
        activeCount: z.number().int(),
        firstSeenAt: z.string().datetime({ offset: true }),
        lastSeenAt: z.string().datetime({ offset: true }),
      })
      .nullable(),
    createdAt: z.string().datetime({ offset: true }),
    updatedAt: z.string().datetime({ offset: true }),
    resolvedAt: z.string().datetime({ offset: true }).nullable(),
    statusHistory: z.array(HistoryEntrySchema).optional(),
  }),
);

export const ReportListResponseSchema = registry.register(
  'ReportListResponse',
  z.object({
    items: z.array(ReportSummarySchema),
    page: z.number().int().min(1),
    pageSize: z.number().int().min(1).max(500),
    total: z.number().int().min(0),
  }),
);

export const PrioritizedInboxSchema = registry.register(
  'PrioritizedInbox',
  z.object({
    items: z.array(ReportSummarySchema),
    counts: z.object({
      byPriority: z.object({
        alta: z.number().int(),
        media: z.number().int(),
        baja: z.number().int(),
      }),
      byStatus: z.object({
        pendiente: z.number().int(),
        en_atencion: z.number().int(),
        resuelto: z.number().int(),
      }),
    }),
    page: z.number().int().min(1),
    pageSize: z.number().int().min(1).max(100),
    total: z.number().int().min(0),
  }),
);

export const CorrectCategoryRequestSchema = registry.register(
  'CorrectReportCategoryRequest',
  z.object({ categoryId: z.int().positive(), expectedCategoryId: z.int().positive() }).strict(),
);

export const ChangeStatusRequestSchema = registry.register(
  'ChangeStatusRequest',
  z.object({
    status: z.enum(['pendiente', 'en_atencion', 'resuelto']),
    expectedStatus: z.enum(['pendiente', 'en_atencion', 'resuelto']).optional(),
    note: z.string().max(280).optional(),
  }),
);

export const ZoneTypeSchema = z.enum(['colegio', 'cuerpo_agua', 'centro_salud', 'otro']);

export const ZoneSchema = registry.register(
  'Zone',
  z.object({
    id: z.uuid(),
    name: z.string(),
    type: ZoneTypeSchema,
    center: z.object({ latitude: z.number(), longitude: z.number() }),
    footprint: z
      .object({
        type: z.literal('MultiPolygon'),
        coordinates: z.array(z.array(z.array(z.array(z.number())))),
      })
      .optional(),
    sourceRef: z.string().optional(),
    radiusM: z.number().int().min(20).max(500),
    weight: z.number().min(0).max(1),
    isActive: z.boolean(),
    createdAt: z.string().datetime({ offset: true }),
    updatedAt: z.string().datetime({ offset: true }),
  }),
);

export const ZoneMutationSchema = registry.register(
  'ZoneMutation',
  ZoneSchema.extend({
    recompute: z
      .object({ queued: z.literal(true), estimatedReports: z.number().int().min(0) })
      .optional(),
  }),
);

export const CreateZoneRequestSchema = registry.register(
  'CreateZoneRequest',
  z
    .object({
      name: z.string().trim().min(3).max(80),
      type: ZoneTypeSchema,
      center: z.object({
        latitude: z.number().min(-90).max(90),
        longitude: z.number().min(-180).max(180),
      }),
      radiusM: z.number().int().min(20).max(500),
    })
    .passthrough()
    .openapi({
      description:
        'The server derives `weight` from `type` (water 1.00, school 0.90, health 0.80, other 0.60). A client-provided weight is ignored.',
    }),
);

export const UpdateZoneRequestSchema = registry.register(
  'UpdateZoneRequest',
  z
    .object({
      name: z.string().trim().min(3).max(80).optional(),
      type: ZoneTypeSchema.optional(),
      center: z
        .object({
          latitude: z.number().min(-90).max(90),
          longitude: z.number().min(-180).max(180),
        })
        .optional(),
      radiusM: z.number().int().min(20).max(500).optional(),
    })
    .passthrough(),
);

// ---------------------------------------------------------------------------
// Paths
// ---------------------------------------------------------------------------

const jsonBody = (schema: z.ZodType) => ({
  required: true,
  content: { 'application/json': { schema } },
});

const problem = (description: string) => ({ description, content: problemContent });

const unauthorized = problem('Missing, malformed or expired bearer token (`UNAUTHORIZED`).');

const forbidden = problem('The authenticated role cannot perform this action (`FORBIDDEN`).');

const validation = problem('Validation error (`VALIDATION_ERROR`, 422).');

registry.registerPath({
  method: 'get',
  path: '/v1/categories',
  tags: ['catalog'],
  summary: 'List the 12 operational categories',
  description:
    'Each category carries its normative `stream`, concrete `examples`, `typeWeight`, derived `referencePriority` (≥80 alta, 55–79 media, <55 baja) and `handlingNote`.',
  security: [{ bearerAuth: [] }],
  responses: {
    200: {
      description: 'Active categories ordered by `sort_order`.',
      content: { 'application/json': { schema: z.array(CategorySchema) } },
    },
    401: unauthorized,
    500: problem500,
  },
});

registry.registerPath({
  method: 'get',
  path: '/v1/streams',
  tags: ['catalog'],
  summary: 'List the 5 normative waste streams',
  description:
    'DL 1278 / NTP 900.058:2019 streams with their color label, token, description and normative examples. `especial` has no NTP color.',
  security: [{ bearerAuth: [] }],
  responses: {
    200: {
      description: 'Streams ordered by `sort_order`.',
      content: { 'application/json': { schema: z.array(StreamResponseSchema) } },
    },
    401: unauthorized,
    500: problem500,
  },
});

registry.registerPath({
  method: 'post',
  path: '/v1/uploads',
  tags: ['media'],
  summary: 'Create a presigned image upload (citizen)',
  description:
    'Returns a 5-minute presigned PUT URL. The key is always `reports/{userId}/{uuid}.{jpg|png|webp}`; accepted types are JPEG, PNG and WebP up to 8 MB.',
  security: [{ bearerAuth: [] }],
  request: { body: jsonBody(UploadRequestSchema) },
  responses: {
    200: {
      description: 'Presigned target.',
      content: { 'application/json': { schema: UploadResponseSchema } },
    },
    401: unauthorized,
    403: forbidden,
    422: validation,
    500: problem500,
  },
});

registry.registerPath({
  method: 'post',
  path: '/v1/reports',
  tags: ['reports'],
  summary: 'Create a report (citizen)',
  description:
    'Validates the uploaded image (magic bytes, ≤8 MB), sanitizes it (EXIF orientation, 1600 px, JPEG 85, no metadata) and writes the 480 px thumbnail. Then, in one transaction: assigns the recurrence cluster, inserts the report, computes the priority in PostgreSQL/PostGIS, writes the initial history row and recomputes up to 100 active peers. Reposting the same `clientUuid` answers 200 with the existing report (no new image work, no duplicate history).',
  security: [{ bearerAuth: [] }],
  request: { body: jsonBody(CreateReportRequestSchema) },
  responses: {
    201: {
      description: 'Report created.',
      content: { 'application/json': { schema: ReportDetailSchema } },
    },
    200: {
      description: 'Idempotent replay: the report already existed.',
      content: { 'application/json': { schema: ReportDetailSchema } },
    },
    400: problem('Malformed image key (`INVALID_IMAGE_KEY`).'),
    401: unauthorized,
    403: problem('The image key belongs to another user, or the caller is not a citizen.'),
    404: problem('Image (`IMAGE_NOT_FOUND`) or category not found.'),
    413: problem('Image larger than 8 MB (`UPLOAD_TOO_LARGE`).'),
    422: problem(
      'Invalid image (`INVALID_IMAGE`), inactive category (`CATEGORY_INACTIVE`) or request validation.',
    ),
    500: problem500,
  },
});

registry.registerPath({
  method: 'get',
  path: '/v1/reports',
  tags: ['reports'],
  summary: 'List/map reports',
  description:
    'Filters: `bbox=minLng,minLat,maxLng,maxLat` (max 500 results), `priority`, `status`, `categoryId`, `stream`, `from`, `to`, `zoneId`, `mine`, `sort=recent|priority`, `page`, `pageSize` (≤100). Summaries exclude citizen identity and include `distanceToNearestZoneM`.',
  security: [{ bearerAuth: [] }],
  request: {
    query: z.object({
      bbox: z.string().optional(),
      priority: z.string().optional(),
      status: z.string().optional(),
      categoryId: z.coerce.number().int().positive().optional(),
      stream: z
        .enum(['aprovechable', 'no_aprovechable', 'organico', 'peligroso', 'especial'])
        .optional(),
      from: z.string().optional(),
      to: z.string().optional(),
      zoneId: z.uuid().optional(),
      mine: z.string().optional(),
      sort: z.enum(['recent', 'priority']).optional(),
      page: z.coerce.number().int().min(1).optional(),
      pageSize: z.coerce.number().int().min(1).max(100).optional(),
    }),
  },
  responses: {
    200: {
      description: 'Page of report summaries.',
      content: { 'application/json': { schema: ReportListResponseSchema } },
    },
    401: unauthorized,
    422: validation,
    500: problem500,
  },
});

registry.registerPath({
  method: 'get',
  path: '/v1/reports/prioritized',
  tags: ['reports'],
  summary: 'Prioritized municipal inbox (D7)',
  description:
    'Entity inbox ordered by `priority_score DESC, captured_at DESC`. Defaults to pendiente + en_atencion from the last 90 days. Filters combine with AND; `zoneId` includes reports within the zone radius plus the configured influence distance (300 m by default). Excludes citizen identity.',
  security: [{ bearerAuth: [] }],
  request: {
    query: z.object({
      priority: z.string().optional().openapi({ example: 'alta,media' }),
      status: z.string().optional().openapi({ example: 'pendiente,en_atencion' }),
      categoryId: z.coerce.number().int().positive().optional(),
      stream: z
        .enum(['aprovechable', 'no_aprovechable', 'organico', 'peligroso', 'especial'])
        .optional(),
      from: z.string().optional(),
      to: z.string().optional(),
      zoneId: z.uuid().optional(),
      page: z.coerce.number().int().min(1).optional(),
      pageSize: z.coerce.number().int().min(1).max(100).optional(),
    }),
  },
  responses: {
    200: {
      description: 'Page plus inbox counters computed without their own dimension filter.',
      content: { 'application/json': { schema: PrioritizedInboxSchema } },
    },
    401: unauthorized,
    403: forbidden,
    422: validation,
    500: problem500,
  },
});

registry.registerPath({
  method: 'get',
  path: '/v1/reports/mine',
  tags: ['reports'],
  summary: 'List the authenticated citizen reports',
  description: 'Same filters as `GET /v1/reports`, forced `mine=true` and `sort=recent`.',
  security: [{ bearerAuth: [] }],
  responses: {
    200: {
      description: 'Page of the caller report summaries.',
      content: { 'application/json': { schema: ReportListResponseSchema } },
    },
    401: unauthorized,
    422: validation,
    500: problem500,
  },
});

registry.registerPath({
  method: 'get',
  path: '/v1/reports/{id}',
  tags: ['reports'],
  summary: 'Report detail',
  description:
    'Any authenticated user can see the image and location. `notes` and `statusHistory` are only returned to the owner or a municipal entity.',
  security: [{ bearerAuth: [] }],
  request: { params: z.object({ id: z.uuid() }) },
  responses: {
    200: {
      description: 'Full report.',
      content: { 'application/json': { schema: ReportDetailSchema } },
    },
    401: unauthorized,
    404: problem('Report not found (`NOT_FOUND`).'),
    500: problem500,
  },
});

registry.registerPath({
  method: 'get',
  path: '/v1/reports/{id}/history',
  tags: ['reports'],
  summary: 'Report status and category history (owner or municipal)',
  security: [{ bearerAuth: [] }],
  request: { params: z.object({ id: z.uuid() }) },
  responses: {
    200: {
      description: 'Report events ordered oldest first.',
      content: { 'application/json': { schema: z.array(HistoryEntrySchema) } },
    },
    401: unauthorized,
    403: forbidden,
    404: problem('Report not found (`NOT_FOUND`).'),
    500: problem500,
  },
});

registry.registerPath({
  method: 'patch',
  path: '/v1/reports/{id}/category',
  tags: ['reports'],
  summary: 'Correct a pending report category (citizen owner)',
  description:
    'Atomically recalculates priority and records the previous and new categories in history.',
  security: [{ bearerAuth: [] }],
  request: { params: z.object({ id: z.uuid() }), body: jsonBody(CorrectCategoryRequestSchema) },
  responses: {
    200: {
      description: 'Updated report with history.',
      content: { 'application/json': { schema: ReportDetailSchema } },
    },
    401: unauthorized,
    403: forbidden,
    404: problem('Report or category not found.'),
    409: problem('Report is no longer pending or expected category is stale.'),
    422: problem('Invalid or inactive category.'),
    500: problem500,
  },
});

registry.registerPath({
  method: 'patch',
  path: '/v1/reports/{id}/status',
  tags: ['reports'],
  summary: 'Change report status (municipal)',
  description:
    'Allowed: pendiente → en_atencion; en_atencion → resuelto; en_atencion → pendiente (note required); resuelto → en_atencion (note required). A stale `expectedStatus` answers 409 STATUS_CONFLICT. Recomputes the report and its cluster peers synchronously.',
  security: [{ bearerAuth: [] }],
  request: { params: z.object({ id: z.uuid() }), body: jsonBody(ChangeStatusRequestSchema) },
  responses: {
    200: {
      description: 'Updated report with history.',
      content: { 'application/json': { schema: ReportDetailSchema } },
    },
    401: unauthorized,
    403: forbidden,
    404: problem('Report not found (`NOT_FOUND`).'),
    409: problem('Stale `expectedStatus` (`STATUS_CONFLICT`).'),
    422: problem('Invalid transition (`INVALID_TRANSITION`) or validation error.'),
    500: problem500,
  },
});

registry.registerPath({
  method: 'get',
  path: '/v1/municipal-districts',
  tags: ['zones'],
  summary: 'List districts available to municipal staff',
  description: 'A district-scoped account only receives its assigned jurisdiction.',
  security: [{ bearerAuth: [] }],
  responses: {
    200: {
      description: 'District directory',
      content: {
        'application/json': {
          schema: z.array(
            z.object({
              code: z.string(),
              district: z.string(),
              municipality: z.string(),
              province: z.string(),
              latitude: z.number(),
              longitude: z.number(),
            }),
          ),
        },
      },
    },
    401: unauthorized,
    403: forbidden,
  },
});

registry.registerPath({
  method: 'get',
  path: '/v1/zones',
  tags: ['zones'],
  summary: 'List sensitive zones',
  description:
    'Filters: `bbox=minLng,minLat,maxLng,maxLat` or `near=lat,lng,radiusM`. Only active zones are returned.',
  security: [{ bearerAuth: [] }],
  request: {
    query: z.object({
      bbox: z.string().optional(),
      near: z.string().optional(),
    }),
  },
  responses: {
    200: {
      description: 'Active zones.',
      content: { 'application/json': { schema: z.array(ZoneSchema) } },
    },
    401: unauthorized,
    422: validation,
    500: problem500,
  },
});

registry.registerPath({
  method: 'post',
  path: '/v1/zones',
  tags: ['zones'],
  summary: 'Create a sensitive zone (municipal)',
  description:
    'The weight is derived from the type by the server. Creation enqueues a `zone_recompute` job for active reports within the configured influence distance (300 m by default) of the zone edge.',
  security: [{ bearerAuth: [] }],
  request: { body: jsonBody(CreateZoneRequestSchema) },
  responses: {
    201: {
      description: 'Zone created and recomputation queued.',
      content: { 'application/json': { schema: ZoneMutationSchema } },
    },
    401: unauthorized,
    403: forbidden,
    422: validation,
    500: problem500,
  },
});

registry.registerPath({
  method: 'patch',
  path: '/v1/zones/{id}',
  tags: ['zones'],
  summary: 'Update a sensitive zone (municipal)',
  description:
    'Accepts name, type, center and radius. Geometry or type changes enqueue `zone_recompute`.',
  security: [{ bearerAuth: [] }],
  request: {
    params: z.object({ id: z.uuid() }),
    body: jsonBody(UpdateZoneRequestSchema),
  },
  responses: {
    200: {
      description: 'Updated zone (with `recompute` when queued).',
      content: { 'application/json': { schema: ZoneMutationSchema } },
    },
    401: unauthorized,
    403: forbidden,
    404: problem('Zone not found (`ZONE_NOT_FOUND`).'),
    422: validation,
    500: problem500,
  },
});

registry.registerPath({
  method: 'delete',
  path: '/v1/zones/{id}',
  tags: ['zones'],
  summary: 'Soft-delete a sensitive zone (municipal)',
  description: 'Sets `isActive=false` and enqueues a recomputation so affected priorities drop.',
  security: [{ bearerAuth: [] }],
  request: { params: z.object({ id: z.uuid() }) },
  responses: {
    200: {
      description: 'Zone deactivated and recomputation queued.',
      content: { 'application/json': { schema: ZoneMutationSchema } },
    },
    401: unauthorized,
    403: forbidden,
    404: problem('Zone not found (`ZONE_NOT_FOUND`).'),
    500: problem500,
  },
});

registry.registerPath({
  method: 'get',
  path: '/v1/media/{key}',
  tags: ['media'],
  summary: 'Authenticated report image proxy',
  description:
    'Only keys under `reports/` are accepted; traversal and absolute URLs are rejected. Images are civic evidence visible to any authenticated user, but never reveal the reporter identity. Responds with the object ETag and `Cache-Control: private, max-age=86400`.',
  security: [{ bearerAuth: [] }],
  request: { params: z.object({ key: z.string() }) },
  responses: {
    200: {
      description: 'Image bytes.',
      content: {
        'image/jpeg': { schema: z.string().openapi({ format: 'binary' }) },
        'image/png': { schema: z.string().openapi({ format: 'binary' }) },
        'image/webp': { schema: z.string().openapi({ format: 'binary' }) },
      },
    },
    400: problem('Key outside `reports/` or malformed (`INVALID_IMAGE_KEY`).'),
    401: unauthorized,
    404: problem('Object not found (`IMAGE_NOT_FOUND`).'),
    500: problem500,
  },
});
