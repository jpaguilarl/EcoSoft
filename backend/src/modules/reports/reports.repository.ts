import type { PoolClient } from 'pg';
import { getPool } from '../../db/pool.js';
import type { CategoryForPriority } from '../catalog/catalog.repository.js';
import type { PriorityLevel } from '../priority/priority.config.js';
import {
  clusterPeerIds,
  createClusterAt,
  findClusterWithin,
  lockGeoCell,
  nearbyActiveReportIds,
  refreshClusterStats,
  recomputeReportInTx,
} from '../priority/priority.repository.js';
import type { PriorityService } from '../priority/priority.service.js';
import {
  enqueueHazardNotification,
  enqueueStatusNotification,
  type HazardNotificationInput,
  type StatusNotificationInput,
} from '../notifications/notifications.repository.js';
import {
  type AiLabel,
  type BBox,
  type CategoryRecord,
  type ClusterSummary,
  type HistoryRecord,
  type ReportRecord,
  type ReportStatus,
} from './types.js';

/**
 * Reports data access. Every SQL statement lives here; the service stays free
 * of SQL and fake services can be injected in hermetic HTTP tests.
 */

export interface ReportListFilter {
  readonly bbox?: BBox;
  readonly priorities?: readonly PriorityLevel[];
  readonly statuses?: readonly ReportStatus[];
  readonly categoryId?: number;
  readonly stream?: string;
  readonly from?: string;
  readonly to?: string;
  readonly zoneId?: string;
  readonly zoneInfluenceM?: number;
  readonly mine?: boolean;
  readonly sort: 'recent' | 'priority';
  readonly page: number;
  readonly pageSize: number;
  readonly viewerId: string;
  readonly districtCode?: string;
}

export interface ReportListResult {
  readonly items: ReportRecord[];
  readonly page: number;
  readonly pageSize: number;
  readonly total: number;
}

/** Inbox counters, each computed without its own dimension filter. */
export interface ReportCounts {
  readonly byPriority: Record<PriorityLevel, number>;
  readonly byStatus: Record<ReportStatus, number>;
}

export interface InsertReportInput {
  readonly userId: string;
  readonly clientUuid: string;
  readonly categoryId: number;
  readonly imageKey: string;
  readonly thumbKey: string;
  readonly imageWidth: number;
  readonly imageHeight: number;
  readonly imageBytes: number;
  readonly latitude: number;
  readonly longitude: number;
  readonly accuracyM: number | null;
  readonly extentEnd?: ReportRecord['extentEnd'];
  readonly capturedAt: Date;
  readonly severity: number;
  readonly notes: string | null;
  readonly aiLabels: readonly AiLabel[];
  readonly aiSuggested: boolean;
  readonly clusterId: string;
}

export interface InsertHistoryInput {
  readonly reportId: string;
  readonly fromStatus: string | null;
  readonly toStatus: ReportStatus;
  readonly changedBy: string;
  readonly note: string | null;
  readonly categoryChange?: HistoryRecord['categoryChange'];
}

export interface ReportsTransaction {
  lockCell(latitude: number, longitude: number): Promise<void>;
  findCluster(latitude: number, longitude: number): Promise<string | null>;
  createCluster(latitude: number, longitude: number): Promise<string>;
  insertReport(input: InsertReportInput): Promise<string>;
  insertHistory(input: InsertHistoryInput): Promise<void>;
  getCategoryForPriority(categoryId: number): Promise<CategoryForPriority | null>;
  recompute(reportId: string): Promise<boolean>;
  peerIds(clusterId: string, excludeId: string | null, limit?: number): Promise<string[]>;
  nearbyIds?(reportId: string): Promise<string[]>;
  refreshCluster(clusterId: string, touchLastSeen?: boolean): Promise<void>;
  getReport(id: string): Promise<ReportRecord | null>;
  lockReport(id: string): Promise<boolean>;
  updateStatus(id: string, status: ReportStatus, resolvedAt: Date | null): Promise<void>;
  updateCategory(id: string, categoryId: number): Promise<void>;
  getHistory(reportId: string): Promise<HistoryRecord[]>;
  enqueueStatusNotification(input: StatusNotificationInput): Promise<void>;
  enqueueHazardNotification(input: HazardNotificationInput): Promise<void>;
}

export interface ReportsRepository {
  findById(id: string): Promise<ReportRecord | null>;
  findByClientUuid(userId: string, clientUuid: string): Promise<ReportRecord | null>;
  list(filter: ReportListFilter): Promise<ReportListResult>;
  counts(filter: ReportListFilter): Promise<ReportCounts>;
  getHistory(reportId: string): Promise<HistoryRecord[]>;
  withTransaction<T>(work: (tx: ReportsTransaction) => Promise<T>): Promise<T>;
}

const REPORT_SELECT = `r.id,
       r.user_id,
       r.client_uuid,
       r.category_id,
       r.image_key,
       r.thumb_key,
       r.image_width,
       r.image_height,
       r.image_bytes,
       ST_Y(r.geom::geometry) AS latitude,
       ST_X(r.geom::geometry) AS longitude,
       r.accuracy_m,
       ST_Y(ST_EndPoint(r.extent::geometry)) AS extent_latitude,
       ST_X(ST_EndPoint(r.extent::geometry)) AS extent_longitude,
       r.captured_at,
       r.severity,
       r.notes,
       r.ai_labels,
       r.ai_suggested,
       r.status,
       r.priority_score::float8 AS priority_score,
       r.priority_level,
       r.priority_breakdown,
       r.cluster_id,
       r.created_at,
       r.updated_at,
       r.resolved_at,
       c.id AS category_id_join,
       c.slug AS category_slug,
       c.name AS category_name,
       c.description AS category_description,
       c.examples AS category_examples,
       c.icon_key,
       c.default_severity,
       c.type_weight,
       c.handling_note,
       c.sort_order,
       c.is_active,
       s.code AS stream_code,
       s.name AS stream_name,
       s.color_label AS stream_color,
       s.color_token AS stream_color_token,
       s.description AS stream_description,
       s.examples AS stream_examples,
       cl.radius_m AS cluster_radius_m,
       cl.first_seen_at AS cluster_first_seen_at,
       cl.last_seen_at AS cluster_last_seen_at,
       cl.report_count AS cluster_report_count,
       cl.active_count AS cluster_active_count,
       ST_Y(cl.centroid::geometry) AS cluster_latitude,
       ST_X(cl.centroid::geometry) AS cluster_longitude,
       (SELECT round(min(CASE
            WHEN z.footprint IS NULL THEN GREATEST(0, ST_Distance(r.footprint, z.center) - z.radius_m)
            ELSE ST_Distance(r.footprint, z.footprint) END)::numeric, 1)
          FROM sensitive_zones z
         WHERE z.is_active) AS distance_to_nearest_zone_m`;

const REPORT_FROM = `FROM reports r
       JOIN categories c ON c.id = r.category_id
       JOIN waste_streams s ON s.code = c.stream
       LEFT JOIN report_clusters cl ON cl.id = r.cluster_id`;

interface RawReportRow extends Record<string, unknown> {
  readonly id: string;
  readonly user_id: string;
  readonly client_uuid: string;
  readonly category_id: number;
  readonly image_key: string;
  readonly thumb_key: string;
  readonly image_width: number;
  readonly image_height: number;
  readonly image_bytes: number;
  readonly latitude: number;
  readonly longitude: number;
  readonly accuracy_m: number | null;
  readonly extent_latitude: number | null;
  readonly extent_longitude: number | null;
  readonly captured_at: Date;
  readonly severity: number;
  readonly notes: string | null;
  readonly ai_labels: readonly AiLabel[] | null;
  readonly ai_suggested: boolean;
  readonly status: ReportStatus;
  readonly priority_score: number;
  readonly priority_level: PriorityLevel;
  readonly priority_breakdown: ReportRecord['priorityBreakdown'];
  readonly cluster_id: string | null;
  readonly created_at: Date;
  readonly updated_at: Date;
  readonly resolved_at: Date | null;
  readonly category_slug: string;
  readonly category_name: string;
  readonly category_description: string;
  readonly category_examples: string[] | null;
  readonly icon_key: string;
  readonly default_severity: number;
  readonly type_weight: number;
  readonly handling_note: string | null;
  readonly sort_order: number;
  readonly is_active: boolean;
  readonly stream_code: string;
  readonly stream_name: string;
  readonly stream_color: string;
  readonly stream_color_token: string;
  readonly stream_description: string;
  readonly stream_examples: string[] | null;
  readonly cluster_radius_m: number | null;
  readonly cluster_first_seen_at: Date | null;
  readonly cluster_last_seen_at: Date | null;
  readonly cluster_report_count: number | null;
  readonly cluster_active_count: number | null;
  readonly cluster_latitude: number | null;
  readonly cluster_longitude: number | null;
  readonly distance_to_nearest_zone_m: string | number | null;
}

function mapCategory(row: RawReportRow): CategoryRecord {
  return {
    id: row.category_id,
    slug: row.category_slug,
    name: row.category_name,
    description: row.category_description,
    examples: row.category_examples ?? [],
    stream: {
      code: row.stream_code,
      name: row.stream_name,
      color: row.stream_color,
      colorToken: row.stream_color_token,
      description: row.stream_description,
      examples: row.stream_examples ?? [],
    },
    iconKey: row.icon_key,
    defaultSeverity: row.default_severity,
    typeWeight: row.type_weight,
    handlingNote: row.handling_note,
    sortOrder: row.sort_order,
    isActive: row.is_active,
  };
}

function mapCluster(row: RawReportRow): ClusterSummary | null {
  if (
    row.cluster_id === null ||
    row.cluster_latitude === null ||
    row.cluster_longitude === null ||
    row.cluster_radius_m === null ||
    row.cluster_first_seen_at === null ||
    row.cluster_last_seen_at === null
  ) {
    return null;
  }
  return {
    id: row.cluster_id,
    centroid: { latitude: row.cluster_latitude, longitude: row.cluster_longitude },
    radiusM: row.cluster_radius_m,
    reportCount: row.cluster_report_count ?? 0,
    activeCount: row.cluster_active_count ?? 0,
    firstSeenAt: row.cluster_first_seen_at,
    lastSeenAt: row.cluster_last_seen_at,
  };
}

function mapReport(row: RawReportRow): ReportRecord {
  const nearestZone =
    row.distance_to_nearest_zone_m === null ? null : Number(row.distance_to_nearest_zone_m);
  return {
    id: row.id,
    userId: row.user_id,
    clientUuid: row.client_uuid,
    category: mapCategory(row),
    imageKey: row.image_key,
    thumbKey: row.thumb_key,
    imageWidth: row.image_width,
    imageHeight: row.image_height,
    imageBytes: row.image_bytes,
    latitude: row.latitude,
    longitude: row.longitude,
    accuracyM: row.accuracy_m,
    ...(row.extent_latitude === null || row.extent_longitude === null
      ? {}
      : { extentEnd: { latitude: row.extent_latitude, longitude: row.extent_longitude } }),
    capturedAt: row.captured_at,
    severity: row.severity,
    notes: row.notes,
    aiLabels: row.ai_labels ?? [],
    aiSuggested: row.ai_suggested,
    status: row.status,
    priorityScore: row.priority_score,
    priorityLevel: row.priority_level,
    priorityBreakdown: row.priority_breakdown ?? ({} as ReportRecord['priorityBreakdown']),
    cluster: mapCluster(row),
    distanceToNearestZoneM: Number.isFinite(nearestZone) ? nearestZone : null,
    createdAt: row.created_at,
    updatedAt: row.updated_at,
    resolvedAt: row.resolved_at,
  };
}

function mapHistory(row: {
  id: string;
  report_id: string;
  from_status: string | null;
  to_status: ReportStatus;
  changed_by: string;
  note: string | null;
  category_change: NonNullable<HistoryRecord['categoryChange']> | null;
  created_at: Date;
}): HistoryRecord {
  return {
    id: row.id,
    reportId: row.report_id,
    fromStatus: row.from_status,
    toStatus: row.to_status,
    changedBy: row.changed_by,
    note: row.note,
    ...(row.category_change === null ? {} : { categoryChange: row.category_change }),
    createdAt: row.created_at,
  };
}

async function fetchReport(client: PoolClient, id: string): Promise<ReportRecord | null> {
  const result = await client.query<RawReportRow>(
    `SELECT ${REPORT_SELECT} ${REPORT_FROM} WHERE r.id = $1`,
    [id],
  );
  const row = result.rows[0];
  return row === undefined ? null : mapReport(row);
}

interface WhereClause {
  readonly sql: string;
  readonly params: unknown[];
}

function buildWhere(filter: ReportListFilter): WhereClause {
  const clauses: string[] = [];
  const params: unknown[] = [];
  const add = (value: unknown): string => {
    params.push(value);
    return `$${params.length}`;
  };

  if (filter.districtCode !== undefined) {
    clauses.push(
      'EXISTS (SELECT 1 FROM municipal_districts d WHERE d.code = ' +
        add(filter.districtCode) +
        ' AND ST_Intersects(d.boundary,r.footprint::geometry))',
    );
  }
  if (filter.bbox !== undefined) {
    const { minLng, minLat, maxLng, maxLat } = filter.bbox;
    clauses.push(
      `r.footprint && ST_MakeEnvelope(${add(minLng)}, ${add(minLat)}, ${add(maxLng)}, ${add(maxLat)}, 4326)::geography`,
    );
  }
  if (filter.priorities !== undefined && filter.priorities.length > 0) {
    clauses.push(`r.priority_level = ANY(${add([...filter.priorities])}::text[])`);
  }
  if (filter.statuses !== undefined && filter.statuses.length > 0) {
    clauses.push(`r.status = ANY(${add([...filter.statuses])}::text[])`);
  }
  if (filter.categoryId !== undefined) {
    clauses.push(`r.category_id = ${add(filter.categoryId)}`);
  }
  if (filter.stream !== undefined) {
    clauses.push(`s.code = ${add(filter.stream)}::citext`);
  }
  if (filter.zoneId !== undefined) {
    clauses.push(
      `EXISTS (SELECT 1 FROM sensitive_zones z
                WHERE z.id = ${add(filter.zoneId)}::uuid
                  AND z.is_active
                  AND ecosoft_zone_within(r.footprint, z.footprint, z.center, z.radius_m, ${add(filter.zoneInfluenceM ?? 500)}))`,
    );
  }
  if (filter.from !== undefined) {
    clauses.push(`r.captured_at >= ${add(filter.from)}::timestamptz`);
  }
  if (filter.to !== undefined) {
    clauses.push(`r.captured_at <= ${add(filter.to)}::timestamptz`);
  }
  if (filter.mine === true) {
    clauses.push(`r.user_id = ${add(filter.viewerId)}::uuid`);
  }

  return {
    sql: clauses.length === 0 ? '' : `WHERE ${clauses.join(' AND ')}`,
    params,
  };
}

export class PgReportsRepository implements ReportsRepository {
  constructor(private readonly priority: PriorityService) {}

  async findById(id: string): Promise<ReportRecord | null> {
    const client = await getPool().connect();
    try {
      return await fetchReport(client, id);
    } finally {
      client.release();
    }
  }

  async findByClientUuid(userId: string, clientUuid: string): Promise<ReportRecord | null> {
    const client = await getPool().connect();
    try {
      const result = await client.query<{ id: string }>(
        `SELECT id FROM reports WHERE user_id = $1 AND client_uuid = $2`,
        [userId, clientUuid],
      );
      const row = result.rows[0];
      return row === undefined ? null : await fetchReport(client, row.id);
    } finally {
      client.release();
    }
  }

  async list(filter: ReportListFilter): Promise<ReportListResult> {
    const where = buildWhere(filter);
    const offset = (filter.page - 1) * filter.pageSize;
    const limit =
      filter.bbox === undefined
        ? filter.pageSize
        : Math.min(filter.pageSize, Math.max(0, 500 - offset));

    const client = await getPool().connect();
    try {
      if (limit === 0) {
        const countResult = await client.query<{ count: number }>(
          `SELECT count(*)::int AS count ${REPORT_FROM} ${where.sql}`,
          where.params,
        );
        const count = countResult.rows[0]?.count ?? 0;
        return {
          items: [],
          page: filter.page,
          pageSize: filter.pageSize,
          total: filter.bbox === undefined ? count : Math.min(count, 500),
        };
      }

      const order =
        filter.sort === 'priority'
          ? 'r.priority_score DESC, r.captured_at DESC, r.id ASC'
          : 'r.captured_at DESC, r.id ASC';

      const result = await client.query<RawReportRow>(
        `SELECT ${REPORT_SELECT} ${REPORT_FROM} ${where.sql}
         ORDER BY ${order}
         LIMIT $${where.params.length + 1} OFFSET $${where.params.length + 2}`,
        [...where.params, limit, offset],
      );

      const countResult = await client.query<{ count: number }>(
        `SELECT count(*)::int AS count ${REPORT_FROM} ${where.sql}`,
        where.params,
      );
      const count = countResult.rows[0]?.count ?? 0;

      return {
        items: result.rows.map(mapReport),
        page: filter.page,
        pageSize: filter.pageSize,
        total: filter.bbox === undefined ? count : Math.min(count, 500),
      };
    } finally {
      client.release();
    }
  }

  async counts(filter: ReportListFilter): Promise<ReportCounts> {
    const byPriorityWhere = buildWhere({
      ...filter,
      priorities: undefined,
    });
    const byStatusWhere = buildWhere({
      ...filter,
      statuses: undefined,
    });
    const client = await getPool().connect();
    try {
      const priorityRows = await client.query<{ priority_level: PriorityLevel; count: number }>(
        `SELECT r.priority_level, count(*)::int AS count ${REPORT_FROM} ${byPriorityWhere.sql}
         GROUP BY r.priority_level`,
        byPriorityWhere.params,
      );
      const statusRows = await client.query<{ status: ReportStatus; count: number }>(
        `SELECT r.status, count(*)::int AS count ${REPORT_FROM} ${byStatusWhere.sql}
         GROUP BY r.status`,
        byStatusWhere.params,
      );
      const byPriority: Record<PriorityLevel, number> = { alta: 0, media: 0, baja: 0 };
      for (const row of priorityRows.rows) byPriority[row.priority_level] = row.count;
      const byStatus: Record<ReportStatus, number> = {
        pendiente: 0,
        en_atencion: 0,
        resuelto: 0,
      };
      for (const row of statusRows.rows) byStatus[row.status] = row.count;
      return { byPriority, byStatus };
    } finally {
      client.release();
    }
  }

  async getHistory(reportId: string): Promise<HistoryRecord[]> {
    const client = await getPool().connect();
    try {
      return await this.readHistory(client, reportId);
    } finally {
      client.release();
    }
  }

  private async readHistory(client: PoolClient, reportId: string): Promise<HistoryRecord[]> {
    const result = await client.query<{
      id: string;
      report_id: string;
      from_status: string | null;
      to_status: ReportStatus;
      changed_by: string;
      note: string | null;
      category_change: NonNullable<HistoryRecord['categoryChange']> | null;
      created_at: Date;
    }>(
      `SELECT id::text AS id, report_id, from_status, to_status, changed_by, note,
              category_change, created_at
       FROM report_status_history
       WHERE report_id = $1
       ORDER BY created_at ASC, report_status_history.id ASC`,
      [reportId],
    );
    return result.rows.map(mapHistory);
  }

  async withTransaction<T>(work: (tx: ReportsTransaction) => Promise<T>): Promise<T> {
    const client = await getPool().connect();
    try {
      await client.query('BEGIN');
      const tx: ReportsTransaction = {
        lockCell: (latitude, longitude) => lockGeoCell(client, latitude, longitude),
        findCluster: (latitude, longitude) => findClusterWithin(client, latitude, longitude),
        createCluster: (latitude, longitude) => createClusterAt(client, latitude, longitude),
        insertReport: (input) => this.insertReport(client, input),
        insertHistory: (input) => this.insertHistory(client, input),
        getCategoryForPriority: (categoryId) => this.getCategoryForPriority(client, categoryId),
        recompute: (reportId) => recomputeReportInTx(client, reportId, this.priority),
        peerIds: (clusterId, excludeId, limit) =>
          clusterPeerIds(client, clusterId, excludeId, limit),
        nearbyIds: (reportId) =>
          nearbyActiveReportIds(
            client,
            reportId,
            this.priority.config.radiusM,
            this.priority.config.windowDays,
          ),
        refreshCluster: (clusterId, touchLastSeen) =>
          refreshClusterStats(client, clusterId, touchLastSeen ?? false),
        getReport: (id) => fetchReport(client, id),
        lockReport: async (id) => {
          const result = await client.query(`SELECT id FROM reports WHERE id = $1 FOR UPDATE`, [
            id,
          ]);
          return (result.rowCount ?? 0) > 0;
        },
        updateStatus: async (id, status, resolvedAt) => {
          await client.query(`UPDATE reports SET status = $2, resolved_at = $3 WHERE id = $1`, [
            id,
            status,
            resolvedAt,
          ]);
        },
        updateCategory: async (id, categoryId) => {
          await client.query(
            `UPDATE reports SET category_id = $2, ai_suggested = false WHERE id = $1`,
            [id, categoryId],
          );
        },
        getHistory: (reportId) => this.readHistory(client, reportId),
        enqueueStatusNotification: async (input) => {
          await enqueueStatusNotification(client, input);
        },
        enqueueHazardNotification: async (input) => {
          await enqueueHazardNotification(client, input);
        },
      };
      const value = await work(tx);
      await client.query('COMMIT');
      return value;
    } catch (error) {
      await client.query('ROLLBACK');
      throw error;
    } finally {
      client.release();
    }
  }

  private async insertReport(client: PoolClient, input: InsertReportInput): Promise<string> {
    const result = await client.query<{ id: string }>(
      `INSERT INTO reports
         (user_id, client_uuid, category_id, image_key, thumb_key, image_width, image_height,
          image_bytes, geom, accuracy_m, captured_at, severity, notes, ai_labels, ai_suggested,
          cluster_id, extent)
       VALUES ($1, $2, $3, $4, $5, $6, $7, $8,
               ST_SetSRID(ST_MakePoint($10, $9), 4326)::geography,
               $11, $12, $13, $14, $15::jsonb, $16, $17,
               CASE WHEN $18::float8 IS NULL THEN NULL ELSE ST_SetSRID(ST_MakeLine(
                 ST_MakePoint($10, $9), ST_MakePoint($19, $18)), 4326)::geography END)
       RETURNING id`,
      [
        input.userId,
        input.clientUuid,
        input.categoryId,
        input.imageKey,
        input.thumbKey,
        input.imageWidth,
        input.imageHeight,
        input.imageBytes,
        input.latitude,
        input.longitude,
        input.accuracyM,
        input.capturedAt,
        input.severity,
        input.notes,
        JSON.stringify(input.aiLabels),
        input.aiSuggested,
        input.clusterId,
        input.extentEnd?.latitude ?? null,
        input.extentEnd?.longitude ?? null,
      ],
    );
    const row = result.rows[0];
    if (row === undefined) throw new Error('insertReport returned no row');
    return row.id;
  }

  private async insertHistory(client: PoolClient, input: InsertHistoryInput): Promise<void> {
    await client.query(
      `INSERT INTO report_status_history
         (report_id, from_status, to_status, changed_by, note, category_change, created_at)
       VALUES ($1, $2, $3, $4, $5, $6, clock_timestamp())`,
      [
        input.reportId,
        input.fromStatus,
        input.toStatus,
        input.changedBy,
        input.note,
        input.categoryChange ?? null,
      ],
    );
  }

  private async getCategoryForPriority(
    client: PoolClient,
    categoryId: number,
  ): Promise<CategoryForPriority | null> {
    const result = await client.query<{
      id: number;
      slug: string;
      stream: string;
      type_weight: number;
      is_active: boolean;
    }>(
      `SELECT id, slug, stream::text AS stream, type_weight, is_active
       FROM categories WHERE id = $1`,
      [categoryId],
    );
    const row = result.rows[0];
    if (row === undefined) return null;
    return {
      id: row.id,
      slug: row.slug,
      stream: row.stream,
      typeWeight: row.type_weight,
      isActive: row.is_active,
    };
  }
}
