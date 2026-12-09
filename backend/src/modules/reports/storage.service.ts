import { randomUUID } from 'node:crypto';
import type { Readable } from 'node:stream';
import {
  DeleteObjectCommand,
  GetObjectCommand,
  HeadObjectCommand,
  ListObjectsV2Command,
  PutObjectCommand,
  type S3Client,
} from '@aws-sdk/client-s3';
import { getSignedUrl } from '@aws-sdk/s3-request-presigner';
import { loadConfig, type AppConfig } from '../../config/env.js';
import { getBucketName, getS3Client } from '../../db/s3.js';
import { AppError } from '../../lib/http-error.js';
import { extensionForContentType, type UploadContentType } from './media-key.js';
import { PgReportStorage } from './postgres-storage.js';

/** Presigned upload TTL mandated by the contract (5 minutes). */
export const UPLOAD_URL_TTL_SECONDS = 300;
/** Maximum accepted upload size (8 MB). */
export const MAX_UPLOAD_BYTES = 8 * 1024 * 1024;

export interface UploadTarget {
  readonly key: string;
  readonly uploadUrl: string;
  readonly method: 'PUT';
  readonly headers: Readonly<Record<string, string>>;
  readonly expiresAt: string;
}

export interface ObjectInfo {
  readonly size: number;
  readonly contentType: string | null;
  readonly etag: string | null;
}

export interface ObjectStream {
  readonly body: Readable;
  readonly contentLength: number;
  readonly contentType: string;
  readonly etag: string;
}

export interface StoredObject {
  readonly key: string;
  readonly lastModified: Date;
  readonly size: number;
}

/**
 * Storage abstraction so services can be tested without MinIO. The default
 * implementation speaks S3 (MinIO locally, R2/S3 in production).
 */
export interface StorageService {
  createPresignedUpload(input: {
    readonly userId: string;
    readonly contentType: UploadContentType;
  }): Promise<UploadTarget>;
  head(key: string): Promise<ObjectInfo | null>;
  getBuffer(key: string): Promise<Buffer>;
  getStream(key: string): Promise<ObjectStream | null>;
  put(key: string, body: Buffer, contentType: string): Promise<void>;
  remove(key: string): Promise<void>;
  list(prefix: string): Promise<StoredObject[]>;
}

function isNotFound(error: unknown): boolean {
  if (typeof error !== 'object' || error === null) return false;
  const candidate = error as { name?: unknown; $metadata?: { httpStatusCode?: unknown } };
  return (
    candidate.name === 'NoSuchKey' ||
    candidate.name === 'NotFound' ||
    candidate.name === 'NoSuchBucket' ||
    candidate.$metadata?.httpStatusCode === 404
  );
}

export class S3StorageService implements StorageService {
  constructor(
    private readonly client: S3Client = getS3Client(),
    private readonly bucket: string = getBucketName(),
  ) {}

  async createPresignedUpload(input: {
    userId: string;
    contentType: UploadContentType;
  }): Promise<UploadTarget> {
    const extension = extensionForContentType(input.contentType);
    const key = `reports/${input.userId}/${randomUUID()}.${extension}`;
    const command = new PutObjectCommand({
      Bucket: this.bucket,
      Key: key,
      ContentType: input.contentType,
    });
    const uploadUrl = await getSignedUrl(this.client, command, {
      expiresIn: UPLOAD_URL_TTL_SECONDS,
    });
    const expiresAt = new Date(Date.now() + UPLOAD_URL_TTL_SECONDS * 1000).toISOString();
    return {
      key,
      uploadUrl,
      method: 'PUT',
      headers: { 'Content-Type': input.contentType },
      expiresAt,
    };
  }

  async head(key: string): Promise<ObjectInfo | null> {
    try {
      const result = await this.client.send(
        new HeadObjectCommand({ Bucket: this.bucket, Key: key }),
      );
      return {
        size: result.ContentLength ?? 0,
        contentType: result.ContentType ?? null,
        etag: result.ETag ?? null,
      };
    } catch (error) {
      if (isNotFound(error)) return null;
      throw error;
    }
  }

  async getBuffer(key: string): Promise<Buffer> {
    const object = await this.getStream(key);
    if (object === null) {
      throw new AppError('IMAGE_NOT_FOUND', 'The image does not exist in storage.');
    }
    const chunks: Buffer[] = [];
    for await (const chunk of object.body) {
      chunks.push(Buffer.isBuffer(chunk) ? chunk : Buffer.from(chunk as Uint8Array));
    }
    return Buffer.concat(chunks);
  }

  async getStream(key: string): Promise<ObjectStream | null> {
    try {
      const result = await this.client.send(
        new GetObjectCommand({ Bucket: this.bucket, Key: key }),
      );
      const body = result.Body;
      if (body === undefined || typeof (body as Readable).pipe !== 'function') {
        return null;
      }
      return {
        body: body as Readable,
        contentLength: result.ContentLength ?? 0,
        contentType: result.ContentType ?? 'application/octet-stream',
        etag: result.ETag ?? `"${key}"`,
      };
    } catch (error) {
      if (isNotFound(error)) return null;
      throw error;
    }
  }

  async put(key: string, body: Buffer, contentType: string): Promise<void> {
    await this.client.send(
      new PutObjectCommand({
        Bucket: this.bucket,
        Key: key,
        Body: body,
        ContentType: contentType,
        CacheControl: 'private, max-age=86400',
      }),
    );
  }

  async remove(key: string): Promise<void> {
    await this.client.send(new DeleteObjectCommand({ Bucket: this.bucket, Key: key }));
  }

  async list(prefix: string): Promise<StoredObject[]> {
    const objects: StoredObject[] = [];
    let continuationToken: string | undefined;
    do {
      const page = await this.client.send(
        new ListObjectsV2Command({
          Bucket: this.bucket,
          Prefix: prefix,
          ContinuationToken: continuationToken,
        }),
      );
      for (const item of page.Contents ?? []) {
        if (item.Key === undefined || item.LastModified === undefined) continue;
        objects.push({
          key: item.Key,
          lastModified: item.LastModified,
          size: item.Size ?? 0,
        });
      }
      continuationToken = page.IsTruncated === true ? page.NextContinuationToken : undefined;
    } while (continuationToken !== undefined);
    return objects;
  }
}

/** Default storage bound to the validated configuration. */
export function createStorageService(
  config: Pick<AppConfig, 'storageBackend' | 'publicBaseUrl'> = loadConfig(),
): StorageService {
  return config.storageBackend === 'postgres'
    ? new PgReportStorage(config.publicBaseUrl)
    : new S3StorageService();
}
