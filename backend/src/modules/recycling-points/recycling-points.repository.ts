import type { PoolClient } from 'pg';
import { getPool } from '../../db/pool.js';
import { AppError } from '../../lib/http-error.js';

export type RecyclingPointType = 'contenedor' | 'centro_acopio' | 'punto_movil';

/** Rectangle filter with the same semantics as zones/reports. */
export interface BBox {
  readonly minLng: number;
  readonly minLat: number;
  readonly maxLng: number;
  readonly maxLat: number;
}

export interface RecyclingPointListFilter {
  readonly bbox?: BBox;
  readonly districtCode?: string;
  readonly near?: {
    readonly latitude: number;
    readonly longitude: number;
    readonly radiusM: number;
  };
  readonly stream?: string;
  readonly categoryId?: number;
  readonly publishedOnly?: boolean;
}

export interface CreateRecyclingPointInput {
  readonly name: string;
  readonly type: RecyclingPointType;
  readonly latitude: number;
  readonly longitude: number;
  readonly address: string | null;
  readonly schedule: string | null;
  readonly acceptedStreams: readonly string[];
  readonly acceptedCategoryIds: readonly number[];
  readonly createdBy: string;
}

export interface UpdateRecyclingPointInput {
  readonly name?: string;
  readonly type?: RecyclingPointType;
  readonly latitude?: number;
  readonly longitude?: number;
  readonly address?: string | null;
  readonly schedule?: string | null;
  readonly acceptedStreams?: readonly string[];
  readonly acceptedCategoryIds?: readonly number[];
}

export interface RecyclingPointRecord {
  readonly id: string;
  readonly name: string;
  readonly type: RecyclingPointType;
  readonly latitude: number;
  readonly longitude: number;
  readonly address: string | null;
  readonly schedule: string | null;
  readonly acceptedStreams: readonly string[];
  readonly acceptedCategoryIds: readonly number[];
  readonly isActive: boolean;
  readonly createdBy: string | null;
  readonly sourceUrl?: string;
  readonly createdAt: Date;
  readonly updatedAt: Date;
}

export interface RecyclingPointsRepository {
  list(filter: RecyclingPointListFilter): Promise<RecyclingPointRecord[]>;
  get(id: string): Promise<RecyclingPointRecord | null>;
  create(input: CreateRecyclingPointInput): Promise<RecyclingPointRecord>;
  update(id: string, input: UpdateRecyclingPointInput): Promise<RecyclingPointRecord>;
  softDelete(id: string): Promise<RecyclingPointRecord>;
}

interface RawRecyclingPointRow {
  readonly id: string;
  readonly name: string;
  readonly type: RecyclingPointType;
  readonly latitude: number;
  readonly longitude: number;
  readonly address: string | null;
  readonly schedule: string | null;
  readonly accepted_streams: string[];
  readonly accepted_category_ids: number[];
  readonly is_active: boolean;
  readonly created_by: string | null;
  readonly source_url: string | null;
  readonly created_at: Date;
  readonly updated_at: Date;
}

const RECYCLING_POINT_SELECT = `id,
       name,
       type,
       ST_Y(location::geometry) AS latitude,
       ST_X(location::geometry) AS longitude,
       address,
       schedule,
       accepted_streams,
       accepted_category_ids,
       is_active,
       created_by,
       source_url,
       created_at,
       updated_at`;

function dedupe<T>(values: readonly T[]): T[] {
  return [...new Set(values)];
}

function mapRecyclingPoint(row: RawRecyclingPointRow): RecyclingPointRecord {
  return {
    id: row.id,
    name: row.name,
    type: row.type,
    latitude: row.latitude,
    longitude: row.longitude,
    address: row.address,
    schedule: row.schedule,
    acceptedStreams: row.accepted_streams,
    acceptedCategoryIds: row.accepted_category_ids,
    isActive: row.is_active,
    createdBy: row.created_by,
    ...(row.source_url === null ? {} : { sourceUrl: row.source_url }),
    createdAt: row.created_at,
    updatedAt: row.updated_at,
  };
}

function notFound(): AppError {
  return new AppError('RECYCLING_POINT_NOT_FOUND', 'The requested recycling point does not exist.');
}

/** Category ids must exist and be active; checked inside the write transaction. */
async function assertCategoriesActive(client: PoolClient, ids: readonly number[]): Promise<void> {
  if (ids.length === 0) return;
  const uniqueIds = dedupe(ids);
  const result = await client.query<{ id: number }>(
    `SELECT id FROM categories WHERE id = ANY($1::int[]) AND is_active`,
    [uniqueIds],
  );
  if (result.rowCount !== uniqueIds.length) {
    throw new AppError('VALIDATION_ERROR', 'The request payload or parameters are invalid.', {
      status: 422,
      errors: [
        {
          path: 'acceptedCategoryIds',
          message: 'must reference existing, active category ids',
        },
      ],
    });
  }
}

export class PgRecyclingPointsRepository implements RecyclingPointsRepository {
  async list(filter: RecyclingPointListFilter): Promise<RecyclingPointRecord[]> {
    const clauses: string[] = ['rp.is_active'];
    if (filter.publishedOnly === true) clauses.push('rp.source_url IS NOT NULL');
    const params: unknown[] = [];
    const add = (value: unknown): string => {
      params.push(value);
      return `$${params.length}`;
    };

    if (filter.districtCode !== undefined) {
      clauses.push(
        'EXISTS (SELECT 1 FROM municipal_districts d WHERE d.code = ' +
          add(filter.districtCode) +
          ' AND ST_Covers(d.boundary,rp.location::geometry))',
      );
    }
    if (filter.bbox !== undefined) {
      const { minLng, minLat, maxLng, maxLat } = filter.bbox;
      clauses.push(
        `rp.location && ST_MakeEnvelope(${add(minLng)}, ${add(minLat)}, ${add(maxLng)}, ${add(maxLat)}, 4326)::geography`,
      );
    }
    if (filter.near !== undefined) {
      clauses.push(
        `ST_DWithin(rp.location, ST_SetSRID(ST_MakePoint(${add(filter.near.longitude)}, ${add(filter.near.latitude)}), 4326)::geography, ${add(filter.near.radiusM)})`,
      );
    }
    if (filter.stream !== undefined) {
      clauses.push(`rp.accepted_streams @> ARRAY[${add(filter.stream)}]::text[]`);
    }
    if (filter.categoryId !== undefined) {
      clauses.push(`rp.accepted_category_ids @> ARRAY[${add(filter.categoryId)}]::int[]`);
    }

    const result = await getPool().query<RawRecyclingPointRow>(
      `SELECT ${RECYCLING_POINT_SELECT} FROM recycling_points rp
       WHERE ${clauses.join(' AND ')}
       ORDER BY rp.created_at ASC, rp.id ASC`,
      params,
    );
    return result.rows.map(mapRecyclingPoint);
  }

  async get(id: string): Promise<RecyclingPointRecord | null> {
    const result = await getPool().query<RawRecyclingPointRow>(
      `SELECT ${RECYCLING_POINT_SELECT} FROM recycling_points rp WHERE rp.id = $1`,
      [id],
    );
    const row = result.rows[0];
    return row === undefined ? null : mapRecyclingPoint(row);
  }

  async create(input: CreateRecyclingPointInput): Promise<RecyclingPointRecord> {
    const client = await getPool().connect();
    try {
      await client.query('BEGIN');
      const acceptedStreams = dedupe(input.acceptedStreams);
      const acceptedCategoryIds = dedupe(input.acceptedCategoryIds);
      await assertCategoriesActive(client, acceptedCategoryIds);
      const result = await client.query<RawRecyclingPointRow>(
        `INSERT INTO recycling_points
           (name, type, location, address, schedule, accepted_streams,
            accepted_category_ids, created_by)
         VALUES ($1, $2, ST_SetSRID(ST_MakePoint($4, $3), 4326)::geography,
                 $5, $6, $7, $8, $9)
         RETURNING ${RECYCLING_POINT_SELECT}`,
        [
          input.name,
          input.type,
          input.latitude,
          input.longitude,
          input.address,
          input.schedule,
          acceptedStreams,
          acceptedCategoryIds,
          input.createdBy,
        ],
      );
      const row = result.rows[0];
      if (row === undefined) throw new Error('create recycling point returned no row');
      await client.query('COMMIT');
      return mapRecyclingPoint(row);
    } catch (error) {
      await client.query('ROLLBACK');
      throw error;
    } finally {
      client.release();
    }
  }

  async update(id: string, input: UpdateRecyclingPointInput): Promise<RecyclingPointRecord> {
    const client = await getPool().connect();
    try {
      await client.query('BEGIN');
      const before = await this.lockAndRead(client, id);
      if (before === null) throw notFound();

      const sets: string[] = [];
      const params: unknown[] = [id];
      const add = (value: unknown): string => {
        params.push(value);
        return `$${params.length}`;
      };

      if (input.name !== undefined) sets.push(`name = ${add(input.name)}`);
      if (input.type !== undefined) sets.push(`type = ${add(input.type)}`);
      if (input.latitude !== undefined && input.longitude !== undefined) {
        sets.push(
          `location = ST_SetSRID(ST_MakePoint(${add(input.longitude)}, ${add(input.latitude)}), 4326)::geography`,
        );
      }
      if (input.address !== undefined) sets.push(`address = ${add(input.address)}`);
      if (input.schedule !== undefined) sets.push(`schedule = ${add(input.schedule)}`);
      if (input.acceptedStreams !== undefined) {
        sets.push(`accepted_streams = ${add(dedupe(input.acceptedStreams))}`);
      }
      if (input.acceptedCategoryIds !== undefined) {
        const ids = dedupe(input.acceptedCategoryIds);
        await assertCategoriesActive(client, ids);
        sets.push(`accepted_category_ids = ${add(ids)}`);
      }

      if (sets.length === 0) {
        await client.query('COMMIT');
        return before;
      }

      const result = await client.query<RawRecyclingPointRow>(
        `UPDATE recycling_points SET ${sets.join(', ')} WHERE id = $1 RETURNING ${RECYCLING_POINT_SELECT}`,
        params,
      );
      const row = result.rows[0];
      if (row === undefined) throw new Error('update recycling point returned no row');
      await client.query('COMMIT');
      return mapRecyclingPoint(row);
    } catch (error) {
      await client.query('ROLLBACK');
      throw error;
    } finally {
      client.release();
    }
  }

  async softDelete(id: string): Promise<RecyclingPointRecord> {
    const client = await getPool().connect();
    try {
      await client.query('BEGIN');
      const result = await client.query<RawRecyclingPointRow>(
        `UPDATE recycling_points SET is_active = false WHERE id = $1 RETURNING ${RECYCLING_POINT_SELECT}`,
        [id],
      );
      const row = result.rows[0];
      if (row === undefined) throw notFound();
      await client.query('COMMIT');
      return mapRecyclingPoint(row);
    } catch (error) {
      await client.query('ROLLBACK');
      throw error;
    } finally {
      client.release();
    }
  }

  private async lockAndRead(client: PoolClient, id: string): Promise<RecyclingPointRecord | null> {
    const result = await client.query<RawRecyclingPointRow>(
      `SELECT ${RECYCLING_POINT_SELECT} FROM recycling_points rp WHERE rp.id = $1 FOR UPDATE`,
      [id],
    );
    const row = result.rows[0];
    return row === undefined ? null : mapRecyclingPoint(row);
  }
}
