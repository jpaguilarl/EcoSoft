import {
  CreateBucketCommand,
  HeadBucketCommand,
  S3Client,
  type S3ClientConfig,
} from '@aws-sdk/client-s3';
import { loadConfig } from '../config/env.js';
import { errorMessage, type ComponentCheck } from '../lib/health.js';

let client: S3Client | undefined;

function buildClientConfig(): S3ClientConfig {
  const { s3 } = loadConfig();
  return {
    endpoint: s3.endpoint,
    region: s3.region,
    forcePathStyle: true,
    credentials: {
      accessKeyId: s3.accessKey,
      secretAccessKey: s3.secretKey,
    },
    maxAttempts: 2,
  };
}

/** Lazily creates the S3 client (MinIO locally, R2/S3 in production). */
export function getS3Client(): S3Client {
  client ??= new S3Client(buildClientConfig());
  return client;
}

export function getBucketName(): string {
  return loadConfig().s3.bucket;
}

/** Probe used by `/readyz`; never throws. */
export async function checkStorage(): Promise<ComponentCheck> {
  const startedAt = Date.now();
  try {
    await getS3Client().send(new HeadBucketCommand({ Bucket: getBucketName() }));
    return { ok: true, latencyMs: Date.now() - startedAt };
  } catch (error) {
    return {
      ok: false,
      latencyMs: Date.now() - startedAt,
      error: errorMessage(error),
    };
  }
}

const IDEMPOTENT_CREATE_ERRORS = new Set(['BucketAlreadyOwnedByYou', 'BucketAlreadyExists']);

/**
 * Creates the configured bucket if it does not exist. Re-running is safe:
 * "already exists" responses from MinIO/S3 are treated as success.
 */
export async function ensureBucket(): Promise<'created' | 'exists'> {
  if (loadConfig().storageBackend === 'postgres') return 'exists';
  const bucket = getBucketName();
  // HeadBucket first: R2 and other S3-compatible providers may not implement
  // CreateBucket through the S3 API, but a pre-created bucket must still pass.
  try {
    await getS3Client().send(new HeadBucketCommand({ Bucket: bucket }));
    return 'exists';
  } catch {
    // Fall through to an explicit create attempt.
  }
  try {
    await getS3Client().send(new CreateBucketCommand({ Bucket: bucket }));
    return 'created';
  } catch (error) {
    const name =
      typeof error === 'object' && error !== null && 'name' in error
        ? String((error as { name: unknown }).name)
        : '';
    if (IDEMPOTENT_CREATE_ERRORS.has(name)) {
      return 'exists';
    }
    throw new Error(`Could not create bucket "${bucket}": ${errorMessage(error)}`, {
      cause: error,
    });
  }
}

/** Releases the S3 client; safe to call multiple times. */
export function closeS3Client(): void {
  const current = client;
  client = undefined;
  current?.destroy();
}
