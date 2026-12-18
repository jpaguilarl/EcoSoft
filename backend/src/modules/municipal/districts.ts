import { query } from '../../db/pool.js';
import { AppError } from '../../lib/http-error.js';

export interface DistrictSummary {
  readonly code: string;
  readonly district: string;
  readonly municipality: string;
  readonly province: string;
  readonly latitude: number;
  readonly longitude: number;
}

export async function listMunicipalDistricts(code?: string): Promise<DistrictSummary[]> {
  const result = await query<DistrictSummary>(
    'SELECT code, district, municipality, province, ' +
      'ST_Y(ST_PointOnSurface(boundary)) AS latitude, ' +
      'ST_X(ST_PointOnSurface(boundary)) AS longitude ' +
      'FROM municipal_districts WHERE ($1::text IS NULL OR code = $1) ORDER BY province, district',
    [code ?? null],
  );
  return result.rows;
}

function outsideDistrict(): AppError {
  return new AppError('FORBIDDEN', 'La ubicación corresponde a otra jurisdicción.');
}

export async function assertDistrictPoint(
  code: string | undefined,
  latitude: number,
  longitude: number,
): Promise<void> {
  if (code === undefined) return;
  const result = await query(
    'SELECT 1 FROM municipal_districts ' +
      'WHERE code = $1 AND ST_Covers(boundary, ST_SetSRID(ST_MakePoint($2,$3),4326))',
    [code, longitude, latitude],
  );
  if (result.rowCount === 0) throw outsideDistrict();
}

const resources = {
  report: { table: 'reports', geometry: 'footprint' },
  zone: { table: 'sensitive_zones', geometry: 'center' },
  recycling: { table: 'recycling_points', geometry: 'location' },
} as const;

export async function districtContainsResource(
  code: string | undefined,
  kind: keyof typeof resources,
  id: string,
): Promise<boolean> {
  if (code === undefined) return true;
  const { table, geometry } = resources[kind];
  const result = await query(
    'SELECT 1 FROM municipal_districts d JOIN ' +
      table +
      ' r ON ST_Intersects(d.boundary, r.' +
      geometry +
      '::geometry) WHERE d.code = $1 AND r.id = $2',
    [code, id],
  );
  return result.rowCount === 1;
}

export async function assertDistrictResource(
  code: string | undefined,
  kind: keyof typeof resources,
  id: string,
): Promise<void> {
  if (!(await districtContainsResource(code, kind, id))) throw outsideDistrict();
}
