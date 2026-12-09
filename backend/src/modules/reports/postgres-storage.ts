import { createHash, randomBytes, randomUUID } from 'node:crypto';
import { Readable } from 'node:stream';
import { raw, Router } from 'express';
import { query } from '../../db/pool.js';
import { AppError } from '../../lib/http-error.js';
import type { ComponentCheck } from '../../lib/health.js';
import { extensionForContentType, type UploadContentType } from './media-key.js';
import {
  MAX_UPLOAD_BYTES,
  UPLOAD_URL_TTL_SECONDS,
  type StorageService,
} from './storage.service.js';

const tokenHeader = 'x-ecosoft-upload';
const digest = (input: string | Buffer) => createHash('sha256').update(input).digest();
const etag = (input: Buffer) => `"${digest(input).toString('hex')}"`;
type MediaInfo = { size: number; contentType: string; etag: string };

export class PgReportStorage implements StorageService {
  constructor(private readonly publicBaseUrl: string) {}

  async createPresignedUpload({
    userId,
    contentType,
  }: {
    userId: string;
    contentType: UploadContentType;
  }) {
    const key = `reports/${userId}/${randomUUID()}.${extensionForContentType(contentType)}`;
    const ticket = randomBytes(32).toString('base64url');
    const expiry = new Date(Date.now() + UPLOAD_URL_TTL_SECONDS * 1000);
    await query('DELETE FROM report_media WHERE upload_expires_at < now() AND body IS NULL');
    await query(
      'INSERT INTO report_media (key, content_type, upload_token_hash, upload_expires_at) VALUES ($1, $2, $3, $4)',
      [key, contentType, digest(ticket), expiry],
    );
    return {
      key,
      method: 'PUT' as const,
      uploadUrl: `${this.publicBaseUrl}/v1/uploads/content`,
      expiresAt: expiry.toISOString(),
      headers: { 'Content-Type': contentType, [tokenHeader]: ticket },
    };
  }

  async head(key: string) {
    const result = await query<MediaInfo>(
      'SELECT octet_length(body) AS size, content_type AS "contentType", etag FROM report_media WHERE key = $1 AND body IS NOT NULL',
      [key],
    );
    return result.rows[0] ?? null;
  }

  private async read(key: string) {
    const result = await query<{ body: Buffer; contentType: string; etag: string }>(
      'SELECT body, content_type AS "contentType", etag FROM report_media WHERE key = $1 AND body IS NOT NULL',
      [key],
    );
    return result.rows[0] ?? null;
  }

  async getBuffer(key: string) {
    const entry = await this.read(key);
    if (!entry) throw new AppError('IMAGE_NOT_FOUND', 'The image does not exist in storage.');
    return entry.body;
  }

  async getStream(key: string) {
    const entry = await this.read(key);
    return entry
      ? {
          body: Readable.from([entry.body]),
          contentLength: entry.body.length,
          contentType: entry.contentType,
          etag: entry.etag,
        }
      : null;
  }

  async put(key: string, body: Buffer, contentType: string) {
    await query(
      `INSERT INTO report_media (key, body, content_type, etag) VALUES ($1, $2, $3, $4)
      ON CONFLICT (key) DO UPDATE SET body = EXCLUDED.body, content_type = EXCLUDED.content_type,
        etag = EXCLUDED.etag, modified_at = now(), upload_token_hash = NULL, upload_expires_at = NULL`,
      [key, body, contentType, etag(body)],
    );
  }

  async remove(key: string) {
    await query('DELETE FROM report_media WHERE key = $1', [key]);
  }

  async list(prefix: string) {
    return (
      await query<{ key: string; lastModified: Date; size: number }>(
        `SELECT key, modified_at AS "lastModified", octet_length(body) AS size
        FROM report_media WHERE starts_with(key, $1) AND body IS NOT NULL`,
        [prefix],
      )
    ).rows;
  }
}

export function createPgUploadRouter(): Router {
  const router = Router();
  router.put(
    '/uploads/content',
    async (req, res, next) => {
      const ticket = req.get(tokenHeader);
      if (!ticket || !/^[A-Za-z0-9_-]{43}$/.test(ticket)) {
        throw new AppError('UNAUTHORIZED', 'Invalid upload ticket.');
      }
      const tokenHash = digest(ticket);
      const ticketStatus = await query<{ content_type: string }>(
        'SELECT content_type FROM report_media WHERE upload_token_hash = $1 AND upload_expires_at > now()',
        [tokenHash],
      );
      if (!ticketStatus.rows[0]) throw new AppError('UNAUTHORIZED', 'Invalid upload ticket.');
      if (req.get('content-type') !== ticketStatus.rows[0].content_type) {
        throw new AppError(
          'UNSUPPORTED_MEDIA_TYPE',
          'The image content type does not match the upload ticket.',
        );
      }
      res.locals['uploadTokenHash'] = tokenHash;
      next();
    },
    raw({ type: 'image/*', limit: MAX_UPLOAD_BYTES, inflate: false }),
    async (req, res) => {
      if (!Buffer.isBuffer(req.body) || req.body.length === 0) {
        throw new AppError('INVALID_IMAGE', 'The upload body must contain image data.');
      }
      const result = await query(
        `UPDATE report_media SET body = $2, etag = $3, modified_at = now(), upload_token_hash = NULL, upload_expires_at = NULL
           WHERE upload_token_hash = $1 AND upload_expires_at > now() AND body IS NULL`,
        [res.locals['uploadTokenHash'], req.body, etag(req.body)],
      );
      if (result.rowCount !== 1) throw new AppError('UNAUTHORIZED', 'Invalid upload ticket.');
      res.status(204).end();
    },
  );
  return router;
}

export async function checkPgStorage(): Promise<ComponentCheck> {
  const start = Date.now();
  await query('SELECT key FROM report_media LIMIT 1');
  return { ok: true, latencyMs: Date.now() - start };
}
