import { createHash, randomBytes } from 'node:crypto';
import { Router } from 'express';
import { z } from 'zod';
import { getPool, query } from '../../db/pool.js';
import { AppError } from '../../lib/http-error.js';
import type { Logger } from '../../lib/logger.js';
import { parseRequest } from '../../lib/validation.js';
import { registry } from '../openapi/registry.js';
import { hashPassword, validatePasswordPolicy } from './password.js';
import { createRateLimiter } from './rate-limit.js';

const startSchema = z.strictObject({ email: z.email() });
const finishSchema = z.strictObject({
  email: z.email(),
  code: z.string().regex(/^[a-f0-9]{32}$/i),
  password: z.string().max(128),
});
const digest = (code: string) => createHash('sha256').update(code.toLowerCase()).digest();

registry.registerPath({
  method: 'post',
  path: '/v1/auth/password/request',
  tags: ['auth'],
  summary: 'Request an email recovery code',
  request: { body: { content: { 'application/json': { schema: startSchema } } } },
  responses: {
    202: { description: 'Request accepted, regardless of whether the email exists.' },
    503: { description: 'The email provider is not configured.' },
  },
});
registry.registerPath({
  method: 'post',
  path: '/v1/auth/password/reset',
  tags: ['auth'],
  summary: 'Consume a recovery code and change the password',
  request: { body: { content: { 'application/json': { schema: finishSchema } } } },
  responses: {
    204: { description: 'Password changed and active refresh tokens revoked.' },
    422: { description: 'Invalid input, expired code, or code already consumed.' },
  },
});

export function createRecoveryRouter(logger: Logger): Router {
  const router = Router();
  const limiter = createRateLimiter();
  router.post('/auth/password/request', async (req, res) => {
    const { email } = parseRequest(startSchema, req.body);
    if (!limiter.hit(`recovery:${req.ip}`).allowed)
      throw new AppError('RATE_LIMITED', 'Espera antes de volver a solicitar un código.');
    const key = process.env['RESEND_API_KEY'];
    const from = process.env['PASSWORD_RESET_FROM'];
    if (!key || !from) {
      res.status(503).json({
        code: 'RECOVERY_UNAVAILABLE',
        detail: 'La recuperación por correo aún no está disponible.',
      });
      return;
    }
    res.status(202).end();
    void (async () => {
      const { rows } = await query<{ id: string }>(
        'SELECT id FROM users WHERE email = $1 AND is_active AND password_hash IS NOT NULL',
        [email.toLowerCase()],
      );
      const user = rows[0];
      if (!user) return;
      const code = randomBytes(16).toString('hex');
      await query(
        `INSERT INTO password_recovery (user_id, code_hash, expires_at) VALUES ($1, $2, now() + interval '20 minutes')
         ON CONFLICT (user_id) DO UPDATE SET code_hash = EXCLUDED.code_hash, expires_at = EXCLUDED.expires_at`,
        [user.id, digest(code)],
      );
      const response = await fetch('https://api.resend.com/emails', {
        method: 'POST',
        headers: { Authorization: `Bearer ${key}`, 'Content-Type': 'application/json' },
        signal: AbortSignal.timeout(10_000),
        body: JSON.stringify({
          from,
          to: [email],
          subject: 'Recupera tu acceso a EcoSoft',
          text: `Ingresa este código en Recuperar contraseña de EcoSoft: ${code}\n\nEl código vence en 20 minutos y solo puede usarse una vez. Si no solicitaste el cambio, ignora este correo.`,
        }),
      });
      if (!response.ok)
        logger.warn({ providerStatus: response.status }, 'Recovery email delivery failed');
    })().catch(() => logger.warn('Recovery request could not be processed'));
  });

  router.post('/auth/password/reset', async (req, res) => {
    const { email, code, password } = parseRequest(finishSchema, req.body);
    if (!limiter.hit(`reset:${req.ip}`).allowed)
      throw new AppError('RATE_LIMITED', 'Espera antes de volver a intentarlo.');
    const policy = validatePasswordPolicy(password);
    if (!policy.valid)
      throw new AppError('VALIDATION_ERROR', 'La contraseña no cumple los requisitos.', {
        status: 422,
        errors: policy.errors,
      });

    const hash = await hashPassword(password);
    const client = await getPool().connect();
    try {
      await client.query('BEGIN');
      const consumed = await client.query<{ user_id: string }>(
        `DELETE FROM password_recovery r USING users u
          WHERE r.user_id = u.id AND u.email = $1 AND u.is_active AND r.code_hash = $2 AND r.expires_at > now()
          RETURNING r.user_id`,
        [email.toLowerCase(), digest(code)],
      );
      const user = consumed.rows[0];
      if (!user)
        throw new AppError('VALIDATION_ERROR', 'El código es incorrecto o está vencido.', {
          status: 422,
        });
      await client.query('UPDATE users SET password_hash = $1 WHERE id = $2', [hash, user.user_id]);
      await client.query(
        'UPDATE refresh_tokens SET revoked_at = now() WHERE user_id = $1 AND revoked_at IS NULL',
        [user.user_id],
      );
      await client.query('COMMIT');
    } catch (error) {
      await client.query('ROLLBACK');
      throw error;
    } finally {
      client.release();
    }
    res.status(204).end();
  });
  return router;
}
