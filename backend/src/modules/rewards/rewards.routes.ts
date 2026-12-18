import { Router, type Request, type Response } from 'express';
import type { PoolClient } from 'pg';
import { z } from 'zod';
import { getPool, query } from '../../db/pool.js';
import { AppError } from '../../lib/http-error.js';
import { parseRequest } from '../../lib/validation.js';
import { createRequireAuth, requireRole, type RequireAuthDeps } from '../auth/middleware.js';
import { registry } from '../openapi/registry.js';
import { assertDistrictResource } from '../municipal/districts.js';

const MINIMUM_BALANCE = 200;
const MAX_REDEMPTIONS_PER_PRODUCT = 2;
const POINTS_PER_REPORT = 10;
const uuid = z.string().uuid();
const redeemInput = z.object({ productId: uuid, requestId: uuid });
const transitionInput = z.object({ status: z.enum(['aprobado', 'entregado', 'rechazado']) });
const rewardsSecurity = [{ bearerAuth: [] }];
const rewardId = z.object({ id: uuid });
const activitySummary = z.object({
  balance: z.number().int(),
  submitted: z.number().int().nonnegative(),
  resolved: z.number().int().nonnegative(),
  accredited: z.number().int().nonnegative(),
});
registry.registerPath({
  method: 'get',
  path: '/v1/rewards/summary',
  tags: ['rewards'],
  security: rewardsSecurity,
  summary: 'Read the citizen activity and eco-points summary',
  responses: {
    200: {
      description: 'Balance and report counters owned by the authenticated citizen.',
      content: { 'application/json': { schema: activitySummary } },
    },
  },
});
registry.registerPath({
  method: 'get',
  path: '/v1/rewards',
  tags: ['rewards'],
  security: rewardsSecurity,
  summary: 'Read the citizen wallet, catalog, credits and redemption history',
  responses: {
    200: { description: 'Wallet, balance required to unlock and remaining allowances.' },
  },
});
registry.registerPath({
  method: 'post',
  path: '/v1/rewards/redemptions',
  tags: ['rewards'],
  security: rewardsSecurity,
  summary: 'Request a redemption once per request ID',
  request: { body: { content: { 'application/json': { schema: redeemInput } } } },
  responses: {
    201: { description: 'Redemption ID.' },
    409: { description: 'Stock, balance or limit conflict.' },
  },
});
registry.registerPath({
  method: 'get',
  path: '/v1/municipal/rewards/reports/{id}/verify',
  tags: ['rewards'],
  security: rewardsSecurity,
  summary: 'Read the recorded eco-points validation for a report',
  request: { params: rewardId },
  responses: {
    200: {
      description: 'Current validation state.',
      content: { 'application/json': { schema: z.object({ verified: z.boolean() }) } },
    },
  },
});
registry.registerPath({
  method: 'post',
  path: '/v1/municipal/rewards/reports/{id}/verify',
  tags: ['rewards'],
  security: rewardsSecurity,
  summary: 'Approve credit for an eligible report exactly once',
  request: { params: rewardId },
  responses: {
    200: { description: 'Whether credit was awarded.' },
    409: { description: 'Ineligible report.' },
  },
});
registry.registerPath({
  method: 'get',
  path: '/v1/municipal/rewards/redemptions',
  tags: ['rewards'],
  security: rewardsSecurity,
  summary: 'List municipal redemptions awaiting approval or delivery',
  responses: { 200: { description: 'Municipal redemption queue.' } },
});
registry.registerPath({
  method: 'patch',
  path: '/v1/municipal/rewards/redemptions/{id}',
  tags: ['rewards'],
  security: rewardsSecurity,
  summary: 'Approve, reject or record delivery of a redemption',
  request: {
    params: rewardId,
    body: { content: { 'application/json': { schema: transitionInput } } },
  },
  responses: {
    204: { description: 'Status updated.' },
    409: { description: 'Invalid status transition.' },
  },
});
const redemptionList = `
  SELECT d.id, p.name AS product, d.cost, d.status, d.created_at AS "createdAt"
    FROM reward_redemptions d JOIN reward_products p ON p.id = d.product_id`;

async function transaction<T>(operation: (client: PoolClient) => Promise<T>): Promise<T> {
  const client = await getPool().connect();
  try {
    await client.query('BEGIN');
    const result = await operation(client);
    await client.query('COMMIT');
    return result;
  } catch (error) {
    await client.query('ROLLBACK');
    throw error;
  } finally {
    client.release();
  }
}

const balanceSql = `
  SELECT (
    (SELECT count(*) * ${POINTS_PER_REPORT} FROM reward_verifications WHERE user_id = $1) -
    COALESCE((SELECT sum(cost) FROM reward_redemptions WHERE user_id = $1 AND status <> 'rechazado'), 0)
  )::int AS balance`;

export function createRewardsRouter(deps: RequireAuthDeps): Router {
  const router = Router();
  const auth = createRequireAuth(deps);
  const citizen = [auth, requireRole('citizen')];
  const municipal = [auth, requireRole('municipal')];

  router.get('/rewards/summary', citizen, async (req: Request, res: Response) => {
    const result = await query<z.infer<typeof activitySummary>>(
      `SELECT wallet.balance,
              (SELECT count(*)::int FROM reports WHERE user_id = $1) AS submitted,
              (SELECT count(*)::int FROM reports WHERE user_id = $1 AND status = 'resuelto') AS resolved,
              (SELECT count(*)::int FROM reward_verifications WHERE user_id = $1) AS accredited
       FROM (${balanceSql}) wallet`,
      [req.auth!.userId],
    );
    res.json(result.rows[0]);
  });

  router.get('/rewards', citizen, async (req: Request, res: Response) => {
    const userId = req.auth!.userId;
    const [balance, products, redemptions, credits] = await Promise.all([
      query<{ balance: number }>(balanceSql, [userId]),
      query(
        `SELECT p.id, p.name, p.category, p.cost, p.stock, p.image_url AS "imageUrl",
            GREATEST(0, ${MAX_REDEMPTIONS_PER_PRODUCT} - (
              SELECT count(*)::int FROM reward_redemptions d
              WHERE d.product_id = p.id AND d.user_id = $1 AND d.status <> 'rechazado'
            )) AS remaining
          FROM reward_products p WHERE p.active ORDER BY p.category, p.cost, p.name`,
        [userId],
      ),
      query(`${redemptionList} WHERE d.user_id = $1 ORDER BY d.created_at DESC LIMIT 100`, [
        userId,
      ]),
      query(
        'SELECT report_id AS "reportId", awarded_at AS "awardedAt" FROM reward_verifications WHERE user_id = $1 ORDER BY awarded_at DESC LIMIT 100',
        [userId],
      ),
    ]);
    res.json({
      balance: balance.rows[0]!.balance,
      minimumBalance: MINIMUM_BALANCE,
      pointsPerReport: POINTS_PER_REPORT,
      products: products.rows,
      redemptions: redemptions.rows,
      credits: credits.rows,
    });
  });

  router.post('/rewards/redemptions', citizen, async (req: Request, res: Response) => {
    const userId = req.auth!.userId;
    const { productId, requestId } = parseRequest(redeemInput, req.body);
    const id = await transaction(async (client) => {
      await client.query('SELECT id FROM users WHERE id = $1 FOR UPDATE', [userId]);
      const existing = await client.query<{ id: string; product_id: string }>(
        'SELECT id, product_id FROM reward_redemptions WHERE user_id = $1 AND request_id = $2',
        [userId, requestId],
      );
      if (existing.rows[0]) {
        if (existing.rows[0].product_id !== productId) {
          throw new AppError('CONFLICT', 'La referencia ya se usó para otro producto.');
        }
        return existing.rows[0].id;
      }
      const {
        rows: [product],
      } = await client.query<{ cost: number; stock: number }>(
        'SELECT cost, stock FROM reward_products WHERE id = $1 AND active FOR UPDATE',
        [productId],
      );
      if (!product || product.stock < 1)
        throw new AppError('CONFLICT', 'Esta recompensa se agotó.');
      const {
        rows: [wallet],
      } = await client.query<{ balance: number }>(balanceSql, [userId]);
      if (wallet!.balance < Math.max(MINIMUM_BALANCE, product.cost)) {
        throw new AppError('CONFLICT', 'Aún no tienes suficientes ecopuntos para este canje.');
      }
      const {
        rows: [prior],
      } = await client.query<{ count: number }>(
        "SELECT count(*)::int FROM reward_redemptions WHERE user_id = $1 AND product_id = $2 AND status <> 'rechazado'",
        [userId, productId],
      );
      if (prior!.count >= MAX_REDEMPTIONS_PER_PRODUCT) {
        throw new AppError('CONFLICT', 'Ya alcanzaste el límite de canjes para este producto.');
      }
      const created = await client.query<{ id: string }>(
        'INSERT INTO reward_redemptions (request_id, user_id, product_id, cost) VALUES ($1, $2, $3, $4) RETURNING id',
        [requestId, userId, productId, product.cost],
      );
      await client.query('UPDATE reward_products SET stock = stock - 1 WHERE id = $1', [productId]);
      return created.rows[0]!.id;
    });
    res.status(201).json({ id });
  });

  router.get(
    '/municipal/rewards/reports/:id/verify',
    municipal,
    async (req: Request, res: Response) => {
      const reportId = parseRequest(uuid, req.params['id']);
      await assertDistrictResource(req.authUser?.municipalDistrictCode, 'report', reportId);
      const record = await query<{ verified: boolean }>(
        `SELECT EXISTS (
        SELECT 1 FROM reward_verifications WHERE report_id = $1
      ) AS verified FROM reports WHERE id = $1`,
        [reportId],
      );
      const status = record.rows[0];
      if (!status) throw new AppError('NOT_FOUND', 'Report not found.');
      res.json(status);
    },
  );

  router.post(
    '/municipal/rewards/reports/:id/verify',
    municipal,
    async (req: Request, res: Response) => {
      const reportId = parseRequest(uuid, req.params['id']);
      await assertDistrictResource(req.authUser?.municipalDistrictCode, 'report', reportId);
      const result = await query(
        `INSERT INTO reward_verifications (report_id, user_id, verified_by)
         SELECT r.id, r.user_id, $2 FROM reports r JOIN users u ON u.id = r.user_id
          WHERE r.id = $1 AND r.status IN ('en_atencion', 'resuelto') AND u.is_active
         ON CONFLICT (report_id) DO NOTHING RETURNING report_id`,
        [reportId, req.auth!.userId],
      );
      if (result.rowCount === 0) {
        const existing = await query('SELECT 1 FROM reward_verifications WHERE report_id = $1', [
          reportId,
        ]);
        if (existing.rowCount === 0) {
          throw new AppError(
            'CONFLICT',
            'Solo se pueden validar reportes en atención o resueltos de cuentas activas.',
          );
        }
      }
      res.json({ awarded: result.rowCount === 1 });
    },
  );

  router.get('/municipal/rewards/redemptions', municipal, async (_req: Request, res: Response) => {
    const result = await query(
      `${redemptionList} WHERE d.status IN ('solicitado', 'aprobado') ORDER BY d.created_at ASC LIMIT 100`,
    );
    res.json(result.rows);
  });

  router.patch(
    '/municipal/rewards/redemptions/:id',
    municipal,
    async (req: Request, res: Response) => {
      const id = parseRequest(uuid, req.params['id']);
      const { status } = parseRequest(transitionInput, req.body);
      await transaction(async (client) => {
        const {
          rows: [owner],
        } = await client.query<{ user_id: string }>(
          'SELECT user_id FROM reward_redemptions WHERE id = $1',
          [id],
        );
        if (!owner) throw new AppError('NOT_FOUND', 'No encontramos el canje.');
        await client.query('SELECT id FROM users WHERE id = $1 FOR UPDATE', [owner.user_id]);
        const {
          rows: [entry],
        } = await client.query<{ status: string; product_id: string }>(
          'SELECT status, product_id FROM reward_redemptions WHERE id = $1 FOR UPDATE',
          [id],
        );
        if (entry!.status === status) return;
        const allowed =
          entry!.status === 'solicitado'
            ? status === 'aprobado' || status === 'rechazado'
            : entry!.status === 'aprobado' && (status === 'entregado' || status === 'rechazado');
        if (!allowed) throw new AppError('CONFLICT', 'Este canje ya cambió de estado.');
        await client.query(
          'UPDATE reward_redemptions SET status = $1, reviewed_by = $2 WHERE id = $3',
          [status, req.auth!.userId, id],
        );
        if (status === 'rechazado') {
          await client.query('UPDATE reward_products SET stock = stock + 1 WHERE id = $1', [
            entry!.product_id,
          ]);
        }
      });
      res.status(204).end();
    },
  );

  return router;
}
