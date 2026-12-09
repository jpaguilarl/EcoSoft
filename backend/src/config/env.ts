import dotenv from 'dotenv';
import { z } from 'zod';
import { parsePriorityConfig, type PriorityConfig } from '../modules/priority/priority.config.js';

// Load `.env` for CLI scripts and local development. In CI/production the
// variables come from the platform and dotenv is a no-op.
dotenv.config({ quiet: true });

const LOG_LEVELS = ['trace', 'debug', 'info', 'warn', 'error', 'fatal', 'silent'] as const;

const S3_VARIABLES = ['S3_ENDPOINT', 'S3_ACCESS_KEY', 'S3_SECRET_KEY', 'S3_BUCKET'] as const;

const envSchema = z.object({
  NODE_ENV: z.enum(['development', 'test', 'production']).default('development'),
  PORT: z.coerce.number().int().min(1).max(65_535).default(3000),
  DATABASE_URL: z
    .string()
    .min(1)
    .refine(
      (value) => /^postgres(ql)?:\/\//i.test(value),
      'DATABASE_URL must be a postgres:// or postgresql:// URL',
    ),
  JWT_SECRET: z.string().min(32, 'JWT_SECRET must be at least 32 characters long'),
  STORAGE_BACKEND: z.enum(['s3', 'postgres']).default('s3'),
  S3_ENDPOINT: z.url('S3_ENDPOINT must be a valid URL').optional(),
  S3_REGION: z.string().min(1).default('us-east-1'),
  S3_ACCESS_KEY: z.string().optional(),
  S3_SECRET_KEY: z.string().optional(),
  S3_BUCKET: z.string().optional(),
  PUBLIC_BASE_URL: z.url('PUBLIC_BASE_URL must be a valid URL').default('http://localhost:3000'),
  LOG_LEVEL: z.enum(LOG_LEVELS).default('info'),
  CORS_ORIGINS: z.string().default('http://localhost:3000'),
  /**
   * Google OAuth 2.0 "Web application" client ID used to validate the `aud`
   * claim of Google ID tokens. Empty disables Google sign-in: the endpoint
   * answers 500 INTERNAL with a safe, fixed message.
   */
  GOOGLE_WEB_CLIENT_ID: z.string().trim().default(''),
  /**
   * D8 push. When the service-account JSON is absent the worker drains the
   * outbox as `failed('push_disabled')`: the in-app inbox still has every
   * notification, so the demo never depends on FCM credentials.
   */
  FIREBASE_SERVICE_ACCOUNT_JSON: z.string().trim().default(''),
  PUSH_DISABLED: z
    .enum(['true', 'false'])
    .default('false')
    .transform((value) => value === 'true'),
});

export type LogLevel = (typeof LOG_LEVELS)[number];
export type NodeEnv = 'development' | 'test' | 'production';

export interface S3Config {
  readonly endpoint: string;
  readonly region: string;
  readonly accessKey: string;
  readonly secretKey: string;
  readonly bucket: string;
}

export interface AppConfig {
  readonly nodeEnv: NodeEnv;
  readonly port: number;
  readonly databaseUrl: string;
  readonly jwtSecret: string;
  readonly s3: S3Config;
  readonly storageBackend?: 's3' | 'postgres';
  readonly publicBaseUrl: string;
  readonly logLevel: LogLevel;
  readonly corsOrigins: readonly string[];
  /** Google Web client ID for ID token verification; empty = Google disabled. */
  readonly googleWebClientId: string;
  /**
   * Firebase service-account JSON (raw or base64) used to sign FCM HTTP v1
   * tokens. Empty disables push delivery.
   */
  readonly firebaseServiceAccountJson: string;
  /** Hard override that disables FCM delivery even with credentials. */
  readonly pushDisabled: boolean;
  /** Validated priority engine configuration (D3). */
  readonly priority: PriorityConfig;
  readonly isDevelopment: boolean;
  readonly isTest: boolean;
  readonly isProduction: boolean;
}

export type EnvSource = Record<string, string | undefined>;

/**
 * Validates and normalizes the process environment.
 *
 * Throws an `Error` with a readable, multi-line message listing every invalid
 * variable when the configuration is incomplete. Secret values are never
 * included in the message.
 */
export function parseConfig(env: EnvSource = process.env): AppConfig {
  const required =
    env.STORAGE_BACKEND === 'postgres'
      ? ['DATABASE_URL', 'JWT_SECRET']
      : ['DATABASE_URL', 'JWT_SECRET', ...S3_VARIABLES];
  const missing = required.filter((key) => (env[key] ?? '').trim() === '');
  if (missing.length > 0) {
    throw new Error(
      [
        'Invalid environment configuration:',
        `  - Missing required variables: ${missing.join(', ')}`,
        '  - Copy backend/.env.example to backend/.env and fill in the values.',
      ].join('\n'),
    );
  }

  const parsed = envSchema.safeParse({
    ...env,
    PUBLIC_BASE_URL: env.PUBLIC_BASE_URL || env.RENDER_EXTERNAL_URL || undefined,
    S3_ENDPOINT: env.S3_ENDPOINT || undefined,
  });
  if (!parsed.success) {
    const details = parsed.error.issues
      .map((issue) => {
        const path = issue.path.join('.') || '(root)';
        return `  - ${path}: ${issue.message}`;
      })
      .join('\n');
    throw new Error(`Invalid environment configuration:\n${details}`);
  }

  const values = parsed.data;
  const corsOrigins = parseCorsOrigins(values.CORS_ORIGINS);

  return {
    nodeEnv: values.NODE_ENV,
    port: values.PORT,
    databaseUrl: values.DATABASE_URL,
    jwtSecret: values.JWT_SECRET,
    storageBackend: values.STORAGE_BACKEND,
    s3: {
      endpoint: values.S3_ENDPOINT ?? '',
      region: values.S3_REGION,
      accessKey: values.S3_ACCESS_KEY ?? '',
      secretKey: values.S3_SECRET_KEY ?? '',
      bucket: values.S3_BUCKET ?? '',
    },
    publicBaseUrl: values.PUBLIC_BASE_URL.replace(/\/+$/, ''),
    logLevel: values.LOG_LEVEL,
    corsOrigins,
    googleWebClientId: values.GOOGLE_WEB_CLIENT_ID,
    firebaseServiceAccountJson: decodeServiceAccount(values.FIREBASE_SERVICE_ACCOUNT_JSON),
    pushDisabled: values.PUSH_DISABLED,
    priority: parsePriorityConfig(env),
    isDevelopment: values.NODE_ENV === 'development',
    isTest: values.NODE_ENV === 'test',
    isProduction: values.NODE_ENV === 'production',
  };
}

function parseCorsOrigins(raw: string): string[] {
  const origins = raw
    .split(',')
    .map((origin) => origin.trim())
    .filter((origin) => origin.length > 0);

  if (origins.length === 0) {
    throw new Error(
      'Invalid environment configuration:\n  - CORS_ORIGINS: at least one origin is required',
    );
  }

  const normalized: string[] = [];
  for (const origin of origins) {
    if (origin === '*') {
      throw new Error(
        'Invalid environment configuration:\n  - CORS_ORIGINS: wildcard "*" is not allowed; list explicit origins',
      );
    }
    let url: URL;
    try {
      url = new URL(origin);
    } catch {
      throw new Error(
        `Invalid environment configuration:\n  - CORS_ORIGINS: "${origin}" is not a valid http(s) origin`,
      );
    }
    if (url.protocol !== 'http:' && url.protocol !== 'https:') {
      throw new Error(
        `Invalid environment configuration:\n  - CORS_ORIGINS: "${origin}" must use http or https`,
      );
    }
    if (url.pathname !== '/' || url.search !== '' || url.hash !== '') {
      throw new Error(
        `Invalid environment configuration:\n  - CORS_ORIGINS: "${origin}" must be an origin without path, query or hash`,
      );
    }
    normalized.push(url.origin);
  }

  return normalized;
}

/**
 * Accepts the service-account JSON inline (Render secret) or base64-encoded
 * (easier to paste). Returns '' untouched when absent.
 */
function decodeServiceAccount(raw: string): string {
  const trimmed = raw.trim();
  if (trimmed === '' || trimmed.startsWith('{')) return trimmed;
  try {
    return Buffer.from(trimmed, 'base64').toString('utf8');
  } catch {
    return trimmed;
  }
}

let cachedConfig: AppConfig | undefined;

/** Loads and caches the configuration for the current process. */
export function loadConfig(): AppConfig {
  cachedConfig ??= parseConfig(process.env);
  return cachedConfig;
}

/** Clears the cached configuration. Intended for tests. */
export function resetConfigCache(): void {
  cachedConfig = undefined;
}
