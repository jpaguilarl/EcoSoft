import type { PoolClient } from 'pg';
import type { PriorityConfig } from './priority.config.js';
import type { PriorityService, PriorityZoneInput } from './priority.service.js';

/**
 * SQL inputs for the pure priority engine plus transactional recomputation
 * helpers. Keeping every distance/count query here means the engine itself stays
 * I/O-free and the query plans are easy to audit (GiST on reports.geom and
 * sensitive_zones.center).
 */

export const CLUSTER_RADIUS_M = 75;
export const CLUSTER_WINDOW_DAYS = 30;
export const MAX_CANDIDATE_ZONES = 50;

export interface PriorityInputs {
  readonly zones: PriorityZoneInput[];
  readonly activeReports: number;
}

const ACTIVE_STATUS_SQL = "('pendiente', 'en_atencion')";

export async function loadPriorityInputs(
  client: PoolClient,
  reportId: string,
  config: PriorityConfig,
): Promise<PriorityInputs> {
  const zonesResult = await client.query<{
    id: string;
    name: string;
    type: string;
    weight: number;
    distance_m: number;
  }>(
    `SELECT z.id,
            z.name,
            z.type,
            z.weight::float8 AS weight,
            CASE WHEN z.footprint IS NULL
              THEN GREATEST(0, ST_Distance(subject.footprint, z.center) - z.radius_m)
              ELSE ST_Distance(subject.footprint, z.footprint) END AS distance_m
     FROM reports subject CROSS JOIN sensitive_zones z
     WHERE subject.id = $1 AND z.is_active
       AND (
         (z.footprint IS NOT NULL AND ST_DWithin(z.footprint, subject.footprint, $2))
         OR (z.footprint IS NULL
             AND ST_DWithin(z.center, subject.footprint, $2 + 500)
             AND ST_DWithin(z.center, subject.footprint, $2 + z.radius_m))
       )
     ORDER BY z.weight * (1 - (CASE WHEN z.footprint IS NULL
              THEN GREATEST(0, ST_Distance(subject.footprint, z.center) - z.radius_m)
              ELSE ST_Distance(subject.footprint, z.footprint) END) / $2) DESC, z.id
     LIMIT $3`,
    [reportId, config.zoneInfluenceM, MAX_CANDIDATE_ZONES],
  );

  const countResult = await client.query<{ count: number }>(
    `SELECT (count(*) + 1)::int AS count
     FROM reports subject
     JOIN reports r ON r.id <> subject.id
       AND r.captured_at >= now() - make_interval(days => $2)
       AND ST_DWithin(r.footprint, subject.footprint, $3)
     WHERE subject.id = $1`,
    [reportId, config.windowDays, config.radiusM],
  );

  return {
    zones: zonesResult.rows.map((row) => ({
      id: row.id,
      name: row.name,
      type: row.type,
      weight: row.weight,
      distanceM: row.distance_m,
    })),
    activeReports: countResult.rows[0]?.count ?? 0,
  };
}

async function loadRecomputableReport(client: PoolClient, reportId: string) {
  const result = await client.query<{
    severity: number;
    categoryId: number;
    categorySlug: string;
    stream: string;
    typeWeight: number;
  }>(
    `SELECT r.severity,
            r.category_id AS "categoryId",
            c.slug AS "categorySlug",
            c.stream::text AS stream,
            c.type_weight AS "typeWeight"
     FROM reports r
     JOIN categories c ON c.id = r.category_id
     WHERE r.id = $1`,
    [reportId],
  );
  return result.rows[0] ?? null;
}

/**
 * Recomputes one report in the caller's transaction. Returns false when the
 * report no longer exists. Persists score, level and the full breakdown.
 */
export async function recomputeReportInTx(
  client: PoolClient,
  reportId: string,
  priority: PriorityService,
): Promise<boolean> {
  const report = await loadRecomputableReport(client, reportId);
  if (report === null) return false;

  const inputs = await loadPriorityInputs(client, reportId, priority.config);
  const result = priority.compute({
    severity: report.severity,
    typeWeight: report.typeWeight,
    stream: report.stream,
    categorySlug: report.categorySlug,
    zones: inputs.zones,
    activeReports: inputs.activeReports,
  });

  const updated = await client.query(
    `UPDATE reports
     SET priority_score = $2,
         priority_level = $3,
         priority_breakdown = $4::jsonb
     WHERE id = $1 AND category_id = $5`,
    [reportId, result.score, result.level, JSON.stringify(result.breakdown), report.categoryId],
  );
  // A background worker must not overwrite a correction calculated while it waited for this row.
  return (updated.rowCount ?? 0) > 0;
}

/** Active reports affected by a recent neighbour, including cross-cluster reports. */
export async function nearbyActiveReportIds(
  client: PoolClient,
  reportId: string,
  radiusM: number,
  windowDays: number,
): Promise<string[]> {
  const result = await client.query<{ id: string }>(
    `SELECT r.id
     FROM reports subject
     JOIN reports r ON r.id <> subject.id AND ST_DWithin(r.footprint, subject.footprint, $2)
     WHERE subject.id = $1 AND r.status IN ${ACTIVE_STATUS_SQL}
       AND subject.captured_at >= now() - make_interval(days => $3)
     ORDER BY r.id
     LIMIT 100`,
    [reportId, radiusM, windowDays],
  );
  return result.rows.map((row) => row.id);
}

/** Active reports of a cluster, excluding one id, capped for synchronous use. */
export async function clusterPeerIds(
  client: PoolClient,
  clusterId: string,
  excludeId: string | null,
  limit = 100,
): Promise<string[]> {
  const result = await client.query<{ id: string }>(
    `SELECT id
     FROM reports
     WHERE cluster_id = $1
       AND status IN ${ACTIVE_STATUS_SQL}
       AND ($2::uuid IS NULL OR id <> $2::uuid)
     ORDER BY created_at ASC
     LIMIT $3`,
    [clusterId, excludeId, limit],
  );
  return result.rows.map((row) => row.id);
}

export async function recomputeReportsInTx(
  client: PoolClient,
  ids: readonly string[],
  priority: PriorityService,
): Promise<number> {
  let count = 0;
  for (const id of ids) {
    if (await recomputeReportInTx(client, id, priority)) count += 1;
  }
  return count;
}

/**
 * Recomputes active reports of a cluster (capped at 100 by default). Used after
 * create/status changes and by the cluster_recompute job.
 */
export async function recomputeClusterInTx(
  client: PoolClient,
  clusterId: string,
  priority: PriorityService,
  limit = 100,
): Promise<number> {
  const ids = await clusterPeerIds(client, clusterId, null, limit);
  return recomputeReportsInTx(client, ids, priority);
}

/** Advisory lock per ~11 m cell to avoid duplicate clusters under concurrency. */
export async function lockGeoCell(
  client: PoolClient,
  latitude: number,
  longitude: number,
): Promise<void> {
  await client.query(
    `SELECT pg_advisory_xact_lock(hashtext(round($1::numeric, 4)::text || ',' || round($2::numeric, 4)::text))`,
    [latitude, longitude],
  );
}

export async function findClusterWithin(
  client: PoolClient,
  latitude: number,
  longitude: number,
  radiusM = CLUSTER_RADIUS_M,
  windowDays = CLUSTER_WINDOW_DAYS,
): Promise<string | null> {
  const point = `SRID=4326;POINT(${longitude} ${latitude})`;
  const result = await client.query<{ id: string }>(
    `SELECT c.id
     FROM report_clusters c
     WHERE c.last_seen_at >= now() - make_interval(days => $2)
       AND ST_DWithin(c.centroid, $1::geography, $3)
     ORDER BY ST_Distance(c.centroid, $1::geography) ASC
     LIMIT 1`,
    [point, windowDays, radiusM],
  );
  return result.rows[0]?.id ?? null;
}

export async function createClusterAt(
  client: PoolClient,
  latitude: number,
  longitude: number,
): Promise<string> {
  const result = await client.query<{ id: string }>(
    `INSERT INTO report_clusters (centroid, radius_m, first_seen_at, last_seen_at, report_count, active_count)
     VALUES (ST_SetSRID(ST_MakePoint($2, $1), 4326)::geography, $3, now(), now(), 0, 0)
     RETURNING id`,
    [latitude, longitude, CLUSTER_RADIUS_M],
  );
  const row = result.rows[0];
  if (row === undefined) throw new Error('createClusterAt returned no row');
  return row.id;
}

/** Recomputes centroid and counts from the reports table (never drifts). */
export async function refreshClusterStats(
  client: PoolClient,
  clusterId: string,
  touchLastSeen = false,
): Promise<void> {
  await client.query(
    `UPDATE report_clusters c
     SET centroid = COALESCE(
           (SELECT ST_Centroid(ST_Collect(r.geom::geometry))::geography
            FROM reports r WHERE r.cluster_id = c.id),
           c.centroid),
         report_count = (SELECT count(*) FROM reports r WHERE r.cluster_id = c.id),
         active_count = (SELECT count(*) FROM reports r
                         WHERE r.cluster_id = c.id AND r.status IN ${ACTIVE_STATUS_SQL}),
         first_seen_at = COALESCE(
           (SELECT min(r.created_at) FROM reports r WHERE r.cluster_id = c.id),
           c.first_seen_at),
         last_seen_at = CASE
           WHEN $2 THEN now()
           ELSE COALESCE((SELECT max(r.created_at) FROM reports r WHERE r.cluster_id = c.id),
                         c.last_seen_at)
         END
     WHERE c.id = $1`,
    [clusterId, touchLastSeen],
  );
}

/** Active reports within `influenceM` of the zone edge (zone create/update). */
export async function activeReportIdsNearZone(
  client: PoolClient,
  zoneId: string,
  influenceM: number,
  limit = 5000,
): Promise<string[]> {
  const result = await client.query<{ id: string }>(
    `SELECT r.id
     FROM reports r
     JOIN sensitive_zones z ON z.id = $1
     WHERE r.status IN ${ACTIVE_STATUS_SQL}
       AND ecosoft_zone_within(r.footprint, z.footprint, z.center, z.radius_m, $2)
     ORDER BY r.created_at ASC
     LIMIT $3`,
    [zoneId, influenceM, limit],
  );
  return result.rows.map((row) => row.id);
}

export async function countActiveReportsNearZone(
  client: PoolClient,
  zoneId: string,
  influenceM: number,
): Promise<number> {
  const result = await client.query<{ count: number }>(
    `SELECT count(*)::int AS count
     FROM reports r
     JOIN sensitive_zones z ON z.id = $1
     WHERE r.status IN ${ACTIVE_STATUS_SQL}
       AND ecosoft_zone_within(r.footprint, z.footprint, z.center, z.radius_m, $2)`,
    [zoneId, influenceM],
  );
  return result.rows[0]?.count ?? 0;
}

export interface EnqueuedJob {
  readonly jobId: string;
  readonly estimatedReports: number;
}

export async function enqueueZoneRecompute(
  client: PoolClient,
  zoneId: string,
  influenceM: number,
): Promise<EnqueuedJob> {
  const estimatedReports = await countActiveReportsNearZone(client, zoneId, influenceM);
  const result = await client.query<{ id: string }>(
    `INSERT INTO priority_jobs (type, zone_id) VALUES ('zone_recompute', $1) RETURNING id`,
    [zoneId],
  );
  const row = result.rows[0];
  if (row === undefined) throw new Error('enqueueZoneRecompute returned no row');
  return { jobId: row.id, estimatedReports };
}

/** Active reports of a category, keyset-paginated for batch recomputation. */
export async function activeReportIdsByCategory(
  client: PoolClient,
  categoryId: number,
  afterId: string | null,
  batchSize: number,
): Promise<string[]> {
  const result = await client.query<{ id: string }>(
    `SELECT id
     FROM reports
     WHERE category_id = $1
       AND status IN ${ACTIVE_STATUS_SQL}
       AND ($2::uuid IS NULL OR id > $2::uuid)
     ORDER BY id ASC
     LIMIT $3`,
    [categoryId, afterId, batchSize],
  );
  return result.rows.map((row) => row.id);
}

/** All active reports, keyset-paginated (nightly recompute / db:recompute). */
export async function activeReportIds(
  client: PoolClient,
  afterId: string | null,
  batchSize: number,
): Promise<string[]> {
  const result = await client.query<{ id: string }>(
    `SELECT id
     FROM reports
     WHERE status IN ${ACTIVE_STATUS_SQL}
       AND ($1::uuid IS NULL OR id > $1::uuid)
     ORDER BY id ASC
     LIMIT $2`,
    [afterId, batchSize],
  );
  return result.rows.map((row) => row.id);
}
