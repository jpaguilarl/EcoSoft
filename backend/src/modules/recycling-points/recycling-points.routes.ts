import { Router, type Request } from 'express';
import { z } from 'zod';
import { AppError } from '../../lib/http-error.js';
import type { Logger } from '../../lib/logger.js';
import { parseRequest } from '../../lib/validation.js';
import { createRequireAuth, requireRole } from '../auth/middleware.js';
import { assertDistrictPoint, assertDistrictResource } from '../municipal/districts.js';
import type { UsersRepository } from '../auth/users.repository.js';
import type { RecyclingPointListFilter } from './recycling-points.repository.js';
import {
  CreateRecyclingPointRequestSchema,
  RecyclingPointsQuerySchema,
  UpdateRecyclingPointRequestSchema,
} from './recycling-points.schemas.js';
import {
  createRecyclingPointsService,
  type RecyclingPointsService,
} from './recycling-points.service.js';

/** Recycling-points HTTP surface, mounted at `/v1` by `createApp`. */
export interface RecyclingPointsRouterDeps {
  readonly users: UsersRepository;
  readonly jwtSecret: string;
  readonly service?: RecyclingPointsService;
  readonly logger: Logger;
}

interface BBox {
  readonly minLng: number;
  readonly minLat: number;
  readonly maxLng: number;
  readonly maxLat: number;
}

function fieldError(path: string, message: string): AppError {
  return new AppError('VALIDATION_ERROR', 'The request payload or parameters are invalid.', {
    status: 422,
    errors: [{ path, message }],
  });
}

function parseUuid(value: string, path: string): string {
  const parsed = z.uuid().safeParse(value);
  if (!parsed.success) throw fieldError(path, 'must be a UUID');
  return parsed.data;
}

function firstParam(value: string | string[] | undefined): string {
  return Array.isArray(value) ? (value[0] ?? '') : (value ?? '');
}

function idParam(req: Request): string {
  return parseUuid(firstParam(req.params.id), 'id');
}

function parseBbox(raw: string): BBox {
  const parts = raw.split(',').map((part) => Number(part.trim()));
  if (parts.length !== 4 || parts.some((part) => !Number.isFinite(part))) {
    throw fieldError('bbox', 'must be four comma-separated numbers: minLng,minLat,maxLng,maxLat');
  }
  const [minLng, minLat, maxLng, maxLat] = parts as [number, number, number, number];
  if (minLng < -180 || maxLng > 180 || minLat < -90 || maxLat > 90) {
    throw fieldError('bbox', 'coordinates are outside the valid longitude/latitude ranges');
  }
  if (minLng >= maxLng || minLat >= maxLat) {
    throw fieldError('bbox', 'must satisfy minLng < maxLng and minLat < maxLat');
  }
  return { minLng, minLat, maxLng, maxLat };
}

function parseNear(raw: string): NonNullable<RecyclingPointListFilter['near']> {
  const parts = raw.split(',').map((part) => Number(part.trim()));
  if (parts.length !== 3 || parts.some((part) => !Number.isFinite(part))) {
    throw fieldError('near', 'must be lat,lng,radiusM');
  }
  const [latitude, longitude, radiusM] = parts as [number, number, number];
  if (latitude < -90 || latitude > 90 || longitude < -180 || longitude > 180) {
    throw fieldError('near', 'latitude/longitude are outside the valid ranges');
  }
  if (radiusM < 20 || radiusM > 500) {
    throw fieldError('near', 'radiusM must be between 20 and 500');
  }
  return { latitude, longitude, radiusM };
}

function actorId(req: Request): string {
  const user = req.authUser;
  if (user === undefined) {
    throw new AppError('UNAUTHORIZED', 'Missing bearer token.');
  }
  return user.id;
}

export function createRecyclingPointsRouter(deps: RecyclingPointsRouterDeps): Router {
  const requireAuth = createRequireAuth({ users: deps.users, jwtSecret: deps.jwtSecret });
  const municipal = [requireAuth, requireRole('municipal')];
  const service = deps.service ?? createRecyclingPointsService();

  const router = Router();

  router.get('/recycling-points/published', async (req, res) => {
    const query = parseRequest(RecyclingPointsQuerySchema, req.query);
    if (query.bbox === undefined) throw fieldError('bbox', 'must be supplied');
    res.status(200).json(await service.list({ bbox: parseBbox(query.bbox), publishedOnly: true }));
  });

  router.get('/recycling-points', requireAuth, async (req, res) => {
    const query = parseRequest(RecyclingPointsQuerySchema, req.query);
    const bbox = query.bbox === undefined ? undefined : parseBbox(query.bbox);
    const near = query.near === undefined ? undefined : parseNear(query.near);
    res.status(200).json(
      await service.list({
        ...(bbox === undefined ? {} : { bbox }),
        ...(near === undefined ? {} : { near }),
        ...(query.stream === undefined ? {} : { stream: query.stream }),
        ...(query.categoryId === undefined ? {} : { categoryId: query.categoryId }),
        ...(query.district === undefined ? {} : { districtCode: query.district }),
      }),
    );
  });

  router.post('/recycling-points', ...municipal, async (req, res) => {
    const startedAt = Date.now();
    const body = parseRequest(CreateRecyclingPointRequestSchema, req.body);
    await assertDistrictPoint(
      req.authUser?.municipalDistrictCode,
      body.location.latitude,
      body.location.longitude,
    );
    const point = await service.create(actorId(req), {
      name: body.name,
      type: body.type,
      latitude: body.location.latitude,
      longitude: body.location.longitude,
      address: body.address ?? null,
      schedule: body.schedule ?? null,
      acceptedStreams: body.acceptedStreams,
      acceptedCategoryIds: body.acceptedCategoryIds,
    });
    deps.logger.info(
      { pointId: point.id, userId: req.authUser?.id, durationMs: Date.now() - startedAt },
      'recycling point created',
    );
    res.status(201).json(point);
  });

  router.patch('/recycling-points/:id', ...municipal, async (req, res) => {
    const startedAt = Date.now();
    const id = idParam(req);
    const body = parseRequest(UpdateRecyclingPointRequestSchema, req.body);
    if (
      body.name === undefined &&
      body.type === undefined &&
      body.location === undefined &&
      body.address === undefined &&
      body.schedule === undefined &&
      body.acceptedStreams === undefined &&
      body.acceptedCategoryIds === undefined
    ) {
      throw fieldError(
        'body',
        'at least one of name, type, location, address, schedule, acceptedStreams or acceptedCategoryIds is required',
      );
    }
    const district = req.authUser?.municipalDistrictCode;
    await assertDistrictResource(district, 'recycling', id);
    if (body.location !== undefined) {
      await assertDistrictPoint(district, body.location.latitude, body.location.longitude);
    }
    const point = await service.update(id, {
      ...(body.name === undefined ? {} : { name: body.name }),
      ...(body.type === undefined ? {} : { type: body.type }),
      ...(body.location === undefined
        ? {}
        : { latitude: body.location.latitude, longitude: body.location.longitude }),
      ...(body.address === undefined ? {} : { address: body.address }),
      ...(body.schedule === undefined ? {} : { schedule: body.schedule }),
      ...(body.acceptedStreams === undefined ? {} : { acceptedStreams: body.acceptedStreams }),
      ...(body.acceptedCategoryIds === undefined
        ? {}
        : { acceptedCategoryIds: body.acceptedCategoryIds }),
    });
    deps.logger.info(
      { pointId: id, userId: req.authUser?.id, durationMs: Date.now() - startedAt },
      'recycling point updated',
    );
    res.status(200).json(point);
  });

  router.delete('/recycling-points/:id', ...municipal, async (req, res) => {
    const startedAt = Date.now();
    const id = idParam(req);
    await assertDistrictResource(req.authUser?.municipalDistrictCode, 'recycling', id);
    const point = await service.remove(id);
    deps.logger.info(
      { pointId: id, userId: req.authUser?.id, durationMs: Date.now() - startedAt },
      'recycling point soft-deleted',
    );
    res.status(200).json(point);
  });

  return router;
}
