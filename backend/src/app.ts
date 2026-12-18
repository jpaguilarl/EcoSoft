import { createPublicInfoRouter } from './modules/info/public-info.routes.js';
import { createRequire } from 'node:module';
import path from 'node:path';
import { Scalar } from '@scalar/express-api-reference';
import cors, { type CorsOptions } from 'cors';
import express, {
  type Express,
  type NextFunction,
  type Request,
  type Response,
  type Router,
} from 'express';
import helmet from 'helmet';
import { pinoHttp } from 'pino-http';
import { loadConfig, type AppConfig } from './config/env.js';
import { checkDatabase } from './db/pool.js';
import { checkStorage } from './db/s3.js';
import { AppError, createErrorHandler } from './lib/http-error.js';
import type { ComponentCheck } from './lib/health.js';
import { createLogger, type Logger } from './lib/logger.js';
import { requestIdMiddleware } from './lib/request-id.js';
import { createAuthRouter } from './modules/auth/auth.routes.js';
import { createRecoveryRouter } from './modules/auth/recovery.routes.js';
import type { GoogleIdTokenVerifier } from './modules/auth/google.js';
import { JoseGoogleIdTokenVerifier } from './modules/auth/google.js';
import type { RateLimiter } from './modules/auth/rate-limit.js';
import { sharedRateLimiter } from './modules/auth/rate-limit.js';
import type { RefreshTokensRepository } from './modules/auth/refresh-tokens.repository.js';
import { PgRefreshTokensRepository } from './modules/auth/refresh-tokens.repository.js';
import type { UsersRepository } from './modules/auth/users.repository.js';
import { PgUsersRepository } from './modules/auth/users.repository.js';
import { createHealthRouter } from './modules/health/health.routes.js';
import { buildOpenApiDocument } from './modules/openapi/document.js';
import { createReportsModule, type ReportsDependencies } from './modules/reports/index.js';
import {
  createRecyclingPointsModule,
  type RecyclingPointsDependencies,
} from './modules/recycling-points/index.js';
import {
  createNotificationsRouter,
  type NotificationsRouterDeps,
} from './modules/notifications/notifications.routes.js';
import type { NotificationsRepository } from './modules/notifications/notifications.repository.js';
import { createRewardsRouter } from './modules/rewards/rewards.routes.js';
import { createAssistantRouter } from './modules/reports/assistant.routes.js';
import { checkPgStorage, createPgUploadRouter } from './modules/reports/postgres-storage.js';

export interface AuthDependencies {
  /** User repository. Defaults to the PostgreSQL implementation. */
  users?: UsersRepository;
  /** Refresh-token repository. Defaults to the PostgreSQL implementation. */
  refreshTokens?: RefreshTokensRepository;
  /** Google ID token verifier. Defaults to jose + Google's remote JWKS. */
  verifyGoogleIdToken?: GoogleIdTokenVerifier;
  /** Rate limiter. Defaults to the shared in-memory instance. */
  rateLimiter?: RateLimiter;
  /**
   * Fully custom router mounted at `/v1` in place of the built-in auth
   * router. Used by hermetic tests that build the router on fakes.
   */
  authRouter?: Router;
}

export interface AppDependencies {
  /** Pre-validated configuration. Defaults to `loadConfig()`. */
  config?: AppConfig;
  /** Pre-built logger. Defaults to a pino logger honoring LOG_LEVEL/NODE_ENV. */
  logger?: Logger;
  /** Database probe used by `/readyz`. Defaults to the pg pool check. */
  checkDatabase?: () => Promise<ComponentCheck>;
  /** Storage probe used by `/readyz`. Defaults to the S3 HeadBucket check. */
  checkStorage?: () => Promise<ComponentCheck>;
  /**
   * Additional routes mounted after the built-in middleware and before the
   * 404 handler. Used by tests now and by feature modules from D2 onwards.
   */
  extraRoutes?: Router;
  /**
   * D2 authentication module wiring. Omitted parts default to the real
   * PostgreSQL-backed router; `authRouter` replaces the whole module.
   */
  auth?: AuthDependencies;
  /**
   * D3 reports/catalog/zones/media wiring. Individual services or the whole
   * router can be injected so hermetic tests never touch PostgreSQL or MinIO.
   */
  reports?: ReportsDependencies;
  /**
   * D8 notifications wiring. Omitted parts default to the PostgreSQL-backed
   * repository; hermetic tests inject a fake repository.
   */
  notifications?: {
    readonly router?: Router;
    readonly repository?: NotificationsRepository;
  };
  /**
   * Recycling-points wiring. Omitted parts default to the PostgreSQL-backed
   * service; hermetic tests inject a fake service or the whole router.
   */
  recyclingPoints?: RecyclingPointsDependencies;
}

/** JSON body limit enforced for every request. */
export const JSON_BODY_LIMIT = '1mb';

const require = createRequire(import.meta.url);

/**
 * The Scalar API reference is served from the local npm package instead of a
 * CDN. Only the self-contained browser bundle is exposed.
 */
function resolveScalarBundle(): string {
  const packageEntry = require.resolve('@scalar/api-reference');
  return path.join(path.dirname(packageEntry), 'browser', 'standalone.js');
}

function buildCorsOptions(config: AppConfig): CorsOptions {
  return {
    origin(origin, callback) {
      // Native Android clients and curl send no Origin header.
      if (origin === undefined || origin === null) {
        callback(null, true);
        return;
      }
      callback(null, config.corsOrigins.includes(origin));
    },
    methods: ['GET', 'HEAD', 'POST', 'PUT', 'PATCH', 'DELETE', 'OPTIONS'],
    allowedHeaders: ['Content-Type', 'Authorization', 'X-Request-Id'],
    exposedHeaders: ['X-Request-Id'],
    credentials: true,
    maxAge: 600,
  };
}

function buildHelmetOptions(config: AppConfig) {
  return {
    contentSecurityPolicy: {
      directives: {
        defaultSrc: ["'self'"],
        baseUri: ["'self'"],
        // Scalar ships inline bootstrap scripts and injects its stylesheet at runtime.
        scriptSrc: ["'self'", "'unsafe-inline'"],
        styleSrc: ["'self'", "'unsafe-inline'"],
        imgSrc: ["'self'", 'data:', 'blob:'],
        fontSrc: ["'self'", 'data:'],
        connectSrc: ["'self'"],
        workerSrc: ["'self'", 'blob:'],
        objectSrc: ["'none'"],
        frameAncestors: ["'none'"],
        formAction: ["'self'"],
        // Local development serves plain HTTP on localhost; upgrading requests
        // to HTTPS would break /docs and the API itself.
        upgradeInsecureRequests: config.isProduction ? [] : null,
      },
    },
  };
}

/**
 * Builds the Express application. All external dependencies can be injected so
 * tests run without PostgreSQL or MinIO.
 */
export function createApp(deps: AppDependencies = {}): Express {
  const config = deps.config ?? loadConfig();
  const logger = deps.logger ?? createLogger(config);
  const checkDatabaseProbe = deps.checkDatabase ?? checkDatabase;
  const checkStorageProbe =
    deps.checkStorage ?? (config.storageBackend === 'postgres' ? checkPgStorage : checkStorage);

  const app = express();
  app.disable('x-powered-by');
  // Render terminates TLS in front of the service: trust one proxy hop so the
  // auth rate limiter keys on the real client IP instead of the load balancer.
  if (config.isProduction) {
    app.set('trust proxy', 1);
  }

  app.use(requestIdMiddleware);

  app.use(
    pinoHttp({
      logger,
      genReqId: (req) => req.id,
      customProps: (req) => ({ traceId: String(req.id) }),
      // Query strings can contain exact coordinates (`bbox=…`, `near=…`), which
      // must never reach the logs. Keep only the path.
      serializers: {
        req: (request) => ({
          id: request.id,
          method: request.method,
          url: typeof request.url === 'string' ? request.url.split('?')[0] : undefined,
        }),
      },
      autoLogging: {
        ignore: (req) => req.url === '/healthz' || req.url === '/readyz',
      },
      customLogLevel: (_req, res, error) => {
        if (error !== undefined) return 'error';
        if (res.statusCode >= 500) return 'error';
        if (res.statusCode >= 400) return 'warn';
        return 'info';
      },
    }),
  );

  app.use(helmet(buildHelmetOptions(config)));
  app.use(cors(buildCorsOptions(config)));
  app.use(express.json({ limit: JSON_BODY_LIMIT, strict: true }));
  if (config.storageBackend === 'postgres') app.use('/v1', createPgUploadRouter());

  app.use(
    createHealthRouter({ checkDatabase: checkDatabaseProbe, checkStorage: checkStorageProbe }),
  );

  app.use(createPublicInfoRouter(config.priority));

  const openApiDocument = buildOpenApiDocument(config);
  app.get('/openapi.json', (_req, res) => {
    res.json(openApiDocument);
  });

  const scalarBundle = resolveScalarBundle();
  app.get('/docs/assets/scalar.js', (_req: Request, res: Response, next: NextFunction) => {
    res.sendFile(
      path.basename(scalarBundle),
      {
        root: path.dirname(scalarBundle),
        headers: { 'Cache-Control': 'public, max-age=31536000, immutable' },
      },
      (error) => {
        if (error) next(error);
      },
    );
  });
  app.use(
    '/docs',
    Scalar({
      url: '/openapi.json',
      cdn: '/docs/assets/scalar.js',
      pageTitle: 'EcoSoft API Reference',
    }),
  );

  // D2 authentication module under /v1. Tests either inject the individual
  // repositories or replace the router wholesale via deps.auth.authRouter.
  const auth = deps.auth ?? {};
  const users = auth.users ?? new PgUsersRepository();
  const authRouter =
    auth.authRouter ??
    createAuthRouter({
      users,
      refreshTokens: auth.refreshTokens ?? new PgRefreshTokensRepository(),
      verifyGoogleIdToken:
        auth.verifyGoogleIdToken ?? new JoseGoogleIdTokenVerifier(config.googleWebClientId),
      rateLimiter: auth.rateLimiter ?? sharedRateLimiter(),
      jwtSecret: config.jwtSecret,
      googleWebClientId: config.googleWebClientId,
    });
  app.use('/v1', authRouter);
  app.use('/v1', createRecoveryRouter(logger));

  // D3 reports/catalog/zones/media. `createReportsModule` is side-effect free:
  // it never starts the priority worker (that belongs to server.ts).
  app.use(
    '/v1',
    createReportsModule({
      config,
      logger,
      users,
      jwtSecret: config.jwtSecret,
      dependencies: deps.reports,
    }),
  );

  // D8 notifications: device tokens and the in-app inbox. The outbox worker
  // lives in server.ts, never here.
  const notifications: NotificationsRouterDeps = {
    users,
    jwtSecret: config.jwtSecret,
    ...(deps.notifications?.repository === undefined
      ? {}
      : { repository: deps.notifications.repository }),
  };
  app.use('/v1', deps.notifications?.router ?? createNotificationsRouter(notifications));
  app.use('/v1', createRewardsRouter({ users, jwtSecret: config.jwtSecret }));
  app.use('/v1', createAssistantRouter({ users, jwtSecret: config.jwtSecret }, logger));

  // Recycling points are informational only: no worker or priority job starts here.
  app.use(
    '/v1',
    createRecyclingPointsModule({
      users,
      jwtSecret: config.jwtSecret,
      logger,
      dependencies: deps.recyclingPoints,
    }),
  );

  if (deps.extraRoutes !== undefined) {
    app.use(deps.extraRoutes);
  }

  app.use((_req, _res, next) => {
    next(new AppError('NOT_FOUND', 'The requested resource does not exist.'));
  });

  app.use(createErrorHandler(logger));

  return app;
}
