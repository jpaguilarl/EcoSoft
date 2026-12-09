import { OpenAPIRegistry, extendZodWithOpenApi } from '@asteasolutions/zod-to-openapi';
import { z } from 'zod';
import { ERROR_CODES } from '../../lib/http-error.js';

extendZodWithOpenApi(z);

export const registry = new OpenAPIRegistry();

const ErrorCodeSchema = registry.register('ErrorCode', z.enum(ERROR_CODES));

const FieldErrorSchema = registry.register(
  'ProblemFieldError',
  z
    .object({
      path: z.string(),
      message: z.string(),
      code: z.string().optional(),
    })
    .openapi({ description: 'One invalid field reported by request validation.' }),
);

const ProblemSchema = registry.register(
  'Problem',
  z
    .object({
      type: z.url().openapi({ example: 'https://ecosoft.app/problems/validation-error' }),
      title: z.string().openapi({ example: 'Validation error' }),
      status: z.number().int().min(400).max(599),
      detail: z.string(),
      code: ErrorCodeSchema,
      traceId: z.string(),
      errors: z.array(FieldErrorSchema).optional(),
    })
    .openapi({
      description:
        'RFC 9457 problem document (application/problem+json). Stack traces are never included.',
    }),
);

const HealthResponseSchema = registry.register(
  'HealthResponse',
  z
    .object({
      status: z.literal('ok'),
    })
    .openapi({
      description: 'Liveness probe result. The process is running and accepting traffic.',
    }),
);

const ComponentHealthSchema = registry.register(
  'ComponentHealth',
  z.object({
    status: z.enum(['up', 'down']),
    latencyMs: z.number().int().min(0),
    error: z.string().optional(),
  }),
);

const ReadinessResponseSchema = registry.register(
  'ReadinessResponse',
  z
    .object({
      status: z.enum(['ok', 'degraded']),
      checks: z.object({
        database: ComponentHealthSchema,
        storage: ComponentHealthSchema,
      }),
    })
    .openapi({
      description:
        'Dependency readiness. Responds 200 when every dependency is up and 503 otherwise.',
    }),
);

const problemContent = {
  'application/problem+json': { schema: ProblemSchema },
} as const;

const problem500 = {
  description: 'Unexpected server error (RFC 9457 problem document).',
  content: problemContent,
};

/** Shared `application/problem+json` media entry for 4xx responses. */
export { problemContent };
/** Shared 500 response definition. */
export { problem500 };

registry.registerPath({
  method: 'get',
  path: '/healthz',
  tags: ['ops'],
  summary: 'Liveness probe',
  description: 'Always returns 200 while the process can serve HTTP. Does not touch dependencies.',
  responses: {
    200: {
      description: 'Process is alive.',
      content: { 'application/json': { schema: HealthResponseSchema } },
    },
    500: problem500,
  },
});

registry.registerPath({
  method: 'get',
  path: '/readyz',
  tags: ['ops'],
  summary: 'Readiness probe',
  description:
    'Checks PostgreSQL (with PostGIS) and object storage. Returns 200 when both respond and 503 with per-component status otherwise.',
  responses: {
    200: {
      description: 'All dependencies are reachable.',
      content: { 'application/json': { schema: ReadinessResponseSchema } },
    },
    503: {
      description: 'At least one dependency is unreachable.',
      content: { 'application/json': { schema: ReadinessResponseSchema } },
    },
  },
});

/** Shared tags, including the forward-looking note for D2. */
export const API_TAGS = [
  {
    name: 'ops',
    description: 'Operational endpoints used by orchestrators and load balancers.',
  },
  {
    name: 'auth',
    description:
      'Authentication and session management (D2): local and Google sign-in, JWT access tokens, rotating refresh tokens and the profile endpoint. Role values are lowercase: `citizen` (CIUDADANO) and `municipal` (ENTIDAD).',
  },
  {
    name: 'catalog',
    description:
      'Normative waste streams (DL 1278 / NTP 900.058:2019) and the 12 operational categories with their server-owned `typeWeight` (D3).',
  },
  {
    name: 'reports',
    description:
      'Citizen reports, map/list queries, detail, history and audited status changes (D3). Priority is computed in PostgreSQL/PostGIS with a versioned breakdown.',
  },
  {
    name: 'zones',
    description:
      'Sensitive receptors (schools, water bodies, health centres) with server-derived weights and asynchronous recomputation (D3).',
  },
  {
    name: 'media',
    description:
      'Presigned uploads and the authenticated image proxy. Images are civic evidence visible to any authenticated user; notes and history stay private (D3).',
  },
  {
    name: 'notifications',
    description:
      'Device tokens for FCM, the in-app notification inbox and unread counts (D8). Push delivery is best-effort: the inbox is authoritative.',
  },
  {
    name: 'rewards',
    description: 'Report verification, citizen wallet and municipal redemption workflow.',
  },
] as const;
