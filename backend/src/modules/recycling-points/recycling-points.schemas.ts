import { z } from 'zod';
import { problem500, problemContent, registry } from '../openapi/registry.js';

/**
 * OpenAPI schemas and paths for the recycling-points feature.
 *
 * The same Zod objects validate request bodies in `recycling-points.routes.ts`,
 * so the document cannot drift from the API. `bbox` and `near` are parsed by
 * dedicated helpers because comma-separated coordinates do not map 1:1 to
 * OpenAPI query parameters.
 */

export const RecyclingPointStreamSchema = z.enum([
  'aprovechable',
  'no_aprovechable',
  'organico',
  'peligroso',
  'especial',
]);

export const RecyclingPointTypeSchema = z.enum(['contenedor', 'centro_acopio', 'punto_movil']);

export const LocationSchema = registry.register(
  'RecyclingPointLocation',
  z.object({
    latitude: z.number().min(-90).max(90).openapi({ example: 4.711 }),
    longitude: z.number().min(-180).max(180).openapi({ example: -74.0721 }),
  }),
);

export const RecyclingPointSchema = registry.register(
  'RecyclingPoint',
  z
    .object({
      id: z.uuid(),
      name: z.string(),
      type: RecyclingPointTypeSchema,
      location: LocationSchema,
      address: z.string().nullable(),
      schedule: z.string().nullable(),
      acceptedStreams: z.array(RecyclingPointStreamSchema),
      acceptedCategoryIds: z.array(z.number().int().positive()),
      isActive: z.boolean(),
      sourceUrl: z.url().optional(),
      createdAt: z.string().datetime({ offset: true }),
      updatedAt: z.string().datetime({ offset: true }),
    })
    .openapi({
      description:
        'Municipal recycling point. Materials reuse the catalog: waste stream codes and operational category ids.',
    }),
);

const hasMaterial = (value: {
  readonly acceptedStreams: readonly unknown[];
  readonly acceptedCategoryIds: readonly unknown[];
}): boolean => value.acceptedStreams.length + value.acceptedCategoryIds.length > 0;

export const CreateRecyclingPointRequestSchema = registry.register(
  'CreateRecyclingPointRequest',
  z
    .object({
      name: z.string().trim().min(3).max(80),
      type: RecyclingPointTypeSchema,
      location: LocationSchema,
      address: z.string().max(200).nullable().optional(),
      schedule: z.string().max(200).nullable().optional(),
      acceptedStreams: z.array(RecyclingPointStreamSchema).default([]),
      acceptedCategoryIds: z.array(z.number().int().positive()).default([]),
    })
    .passthrough()
    .refine(hasMaterial, {
      path: ['acceptedStreams'],
      message: 'at least one stream or category id is required',
    })
    .openapi({
      description:
        'At least one of `acceptedStreams` (catalog stream codes) or `acceptedCategoryIds` (active category ids) is required. Duplicates are collapsed on write.',
    }),
);

export const UpdateRecyclingPointRequestSchema = registry.register(
  'UpdateRecyclingPointRequest',
  z
    .object({
      name: z.string().trim().min(3).max(80).optional(),
      type: RecyclingPointTypeSchema.optional(),
      location: LocationSchema.optional(),
      address: z.string().max(200).nullable().optional(),
      schedule: z.string().max(200).nullable().optional(),
      acceptedStreams: z.array(RecyclingPointStreamSchema).optional(),
      acceptedCategoryIds: z.array(z.number().int().positive()).optional(),
    })
    .passthrough()
    .openapi({ description: 'Partial update. An empty patch is rejected with 422.' }),
);

export const RecyclingPointsQuerySchema = z.object({
  bbox: z.string().optional(),
  near: z.string().optional(),
  stream: RecyclingPointStreamSchema.optional(),
  categoryId: z.coerce.number().int().positive().optional(),
  district: z
    .string()
    .regex(/^\d{6}$/)
    .optional(),
});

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

const notFound = problem('Recycling point not found (`RECYCLING_POINT_NOT_FOUND`).');

const validation = problem('Validation error (`VALIDATION_ERROR`, 422).');

registry.registerPath({
  method: 'get',
  path: '/v1/recycling-points/published',
  tags: ['recycling-points'],
  summary: 'Find sourced public recycling stations without signing in',
  request: { query: z.object({ bbox: z.string() }) },
  responses: {
    200: {
      description: 'Active public stations inside the bounding box.',
      content: { 'application/json': { schema: z.array(RecyclingPointSchema) } },
    },
    422: validation,
    500: problem500,
  },
});

registry.registerPath({
  method: 'get',
  path: '/v1/recycling-points',
  tags: ['recycling-points'],
  summary: 'List active recycling points',
  description:
    'Filters: `bbox=minLng,minLat,maxLng,maxLat`, `near=lat,lng,radiusM`, `stream=<code>` and `categoryId=<int>`. Readable by any authenticated user.',
  security: [{ bearerAuth: [] }],
  request: {
    query: z.object({
      bbox: z.string().optional(),
      near: z.string().optional(),
      stream: RecyclingPointStreamSchema.optional(),
      categoryId: z.coerce.number().int().positive().optional(),
    }),
  },
  responses: {
    200: {
      description: 'Active recycling points ordered by creation time.',
      content: { 'application/json': { schema: z.array(RecyclingPointSchema) } },
    },
    401: unauthorized,
    403: forbidden,
    404: notFound,
    422: validation,
    500: problem500,
  },
});

registry.registerPath({
  method: 'post',
  path: '/v1/recycling-points',
  tags: ['recycling-points'],
  summary: 'Create a recycling point (municipal)',
  description:
    'Writes geography(Point, 4326) and validates every category id against the active catalog inside the same transaction.',
  security: [{ bearerAuth: [] }],
  request: { body: jsonBody(CreateRecyclingPointRequestSchema) },
  responses: {
    201: {
      description: 'Recycling point created.',
      content: { 'application/json': { schema: RecyclingPointSchema } },
    },
    401: unauthorized,
    403: forbidden,
    404: notFound,
    422: validation,
    500: problem500,
  },
});

registry.registerPath({
  method: 'patch',
  path: '/v1/recycling-points/{id}',
  tags: ['recycling-points'],
  summary: 'Update a recycling point (municipal)',
  description: 'Partial update of name, type, location, address, schedule or accepted materials.',
  security: [{ bearerAuth: [] }],
  request: {
    params: z.object({ id: z.uuid() }),
    body: jsonBody(UpdateRecyclingPointRequestSchema),
  },
  responses: {
    200: {
      description: 'Updated recycling point.',
      content: { 'application/json': { schema: RecyclingPointSchema } },
    },
    401: unauthorized,
    403: forbidden,
    404: notFound,
    422: validation,
    500: problem500,
  },
});

registry.registerPath({
  method: 'delete',
  path: '/v1/recycling-points/{id}',
  tags: ['recycling-points'],
  summary: 'Deactivate a recycling point (municipal)',
  description: 'Soft delete: returns the point with `isActive=false`; no priority work is queued.',
  security: [{ bearerAuth: [] }],
  request: { params: z.object({ id: z.uuid() }) },
  responses: {
    200: {
      description: 'Deactivated recycling point.',
      content: { 'application/json': { schema: RecyclingPointSchema } },
    },
    401: unauthorized,
    403: forbidden,
    404: notFound,
    422: validation,
    500: problem500,
  },
});
