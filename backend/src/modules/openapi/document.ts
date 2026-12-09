import { OpenApiGeneratorV31 } from '@asteasolutions/zod-to-openapi';
import type { AppConfig } from '../../config/env.js';
import { API_TAGS, registry } from './registry.js';
// Side-effect imports: register the D2 auth and D3 reporting schemas/paths in
// the shared registry before the document is generated.
import '../auth/auth.schemas.js';
import '../auth/recovery.routes.js';
import '../reports/reports.schemas.js';
import '../rewards/rewards.routes.js';

export const API_VERSION = '0.1.0';

/**
 * Builds the OpenAPI 3.1 document from the Zod registry.
 *
 * The same document is served at `/openapi.json` and consumed by Scalar at
 * `/docs`. New modules register their schemas and paths in `registry.ts`
 * (auth does so in `../auth/auth.schemas.ts`).
 */
export function buildOpenApiDocument(config: Pick<AppConfig, 'publicBaseUrl'>) {
  const generator = new OpenApiGeneratorV31(registry.definitions);

  const document = generator.generateDocument({
    openapi: '3.1.0',
    info: {
      title: 'EcoSoft API',
      version: API_VERSION,
      description: [
        'REST API for EcoSoft: citizen waste reports, municipal triage and notifications.',
        '',
        'Conventions: `/v1` prefix for business endpoints, camelCase JSON, ISO-8601 UTC dates,',
        'UUID identifiers and RFC 9457 `application/problem+json` errors.',
        '',
        'Authentication (D2): email/password and Google sign-in, 15-minute HS256 access tokens',
        '(`aud=ecosoft-android`) and opaque rotating refresh tokens (30 days, family revocation on',
        'reuse). Send `Authorization: Bearer <accessToken>` on protected endpoints.',
        '',
        'Reports (D3): two-axis waste classification (normative stream + operational category),',
        'presigned uploads sanitized with sharp, PostGIS recurrence clusters and a versioned',
        'priority engine (0.35·S + 0.25·T + 0.25·P + 0.15·F).',
      ].join('\n'),
      license: { name: 'Proprietary' },
    },
    servers: [
      {
        url: config.publicBaseUrl,
        description: 'Configured PUBLIC_BASE_URL',
      },
    ],
    tags: [...API_TAGS],
  });

  // The generator has no first-class security-scheme registration; attach the
  // HTTP bearer scheme used by the protected paths.
  document.components ??= {};
  document.components.securitySchemes = {
    bearerAuth: {
      type: 'http',
      scheme: 'bearer',
      bearerFormat: 'JWT',
      description: 'Access token issued by /v1/auth/* (HS256, 15 minutes).',
    },
  };

  return document;
}
