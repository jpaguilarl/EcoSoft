import type { PriorityConfig, PriorityLevel } from './priority.config.js';

/**
 * Pure priority engine (D3).
 *
 * No I/O: every input arrives as a plain value so the formula can be unit
 * tested without PostgreSQL. SQL that produces `zones` and `activeReports`
 * lives in the repositories.
 *
 *   score = 0.35·S + 0.25·T + 0.25·P + 0.15·F
 *
 * - S severity: (severity - 1) / 2 × 100 → 0 / 50 / 100
 * - T type: categories.type_weight (server-owned, 0..100)
 * - P proximity: max over active zones of 100 × weight × (1 − d/500) while
 *   the report is within `zoneInfluenceM` of the zone edge
 * - F frequency: min(100, max(0, n − 1) × 25), n = active reports in radius
 *
 * Hazard floor: a `peligroso` stream is never shown as `baja`; the score is
 * raised to PRIORITY_MEDIA_MIN and the original score is kept in the breakdown.
 */

export interface PriorityZoneInput {
  readonly id: string;
  readonly name: string;
  readonly type: string;
  /** Zone weight: 1.00 water, 0.90 school, 0.80 health centre, 0.60 other. */
  readonly weight: number;
  /** Distance from the report to the zone EDGE in metres (already clamped ≥0). */
  readonly distanceM: number;
}

export interface ComputePriorityInput {
  readonly severity: number;
  readonly typeWeight: number;
  readonly stream: string;
  /** Catalog slug, echoed in the breakdown for the municipal console. */
  readonly categorySlug?: string;
  readonly zones: readonly PriorityZoneInput[];
  /** Active reports within the radius/window, INCLUDING the current one. */
  readonly activeReports: number;
  readonly config: PriorityConfig;
}

export interface PriorityTypeBreakdown {
  readonly categorySlug: string;
  readonly stream: string;
  readonly value: number;
  readonly weight: number;
}

export interface PrioritySeverityBreakdown {
  readonly value: number;
  readonly score: number;
  readonly weight: number;
}

export interface PriorityProximityBreakdown {
  readonly score: number;
  readonly weight: number;
  readonly zoneId?: string;
  readonly zoneName?: string;
  readonly zoneType?: string;
  readonly distanceM?: number;
}

export interface PriorityFrequencyBreakdown {
  readonly activeReports: number;
  readonly score: number;
  readonly weight: number;
}

/** Exactly the keys stored in `reports.priority_breakdown` (§3.3). */
export interface PriorityBreakdown {
  readonly configVersion: number;
  readonly type: PriorityTypeBreakdown;
  readonly severity: PrioritySeverityBreakdown;
  readonly proximity: PriorityProximityBreakdown;
  readonly frequency: PriorityFrequencyBreakdown;
  readonly total: number;
  readonly scoreBeforeFloor: number;
  readonly level: PriorityLevel;
  readonly appliedFloor: boolean;
}

export interface PriorityResult {
  readonly score: number;
  readonly level: PriorityLevel;
  readonly breakdown: PriorityBreakdown;
  readonly scoreBeforeFloor: number;
  readonly appliedFloor: boolean;
}

const HAZARDOUS_STREAM = 'peligroso';

/** Half-up rounding to `decimals`, avoiding binary floating-point surprises. */
export function roundHalfUp(value: number, decimals = 2): number {
  if (!Number.isFinite(value)) return 0;
  const factor = 10 ** decimals;
  const scaled = value * factor;
  const rounded = Math.sign(scaled) * Math.round(Math.abs(scaled) + 1e-9);
  return rounded / factor;
}

function clamp(value: number, min: number, max: number): number {
  return Math.min(max, Math.max(min, value));
}

/** Level for an already computed score (exported for threshold tests). */
export function resolveLevel(score: number, config: PriorityConfig): PriorityLevel {
  if (score >= config.altaMin) return 'alta';
  if (score >= config.mediaMin) return 'media';
  return 'baja';
}

/** Severity 1/2/3 → 0/50/100. */
export function severityScore(severity: number): number {
  return ((clamp(severity, 1, 3) - 1) / 2) * 100;
}

/**
 * Proximity score 0..100. `distanceM` is the distance to the zone edge
 * (d = max(0, ST_Distance(report, center) − radius)). Beyond the influence
 * radius the contribution is 0.
 */
export function proximityScore(
  zones: readonly PriorityZoneInput[],
  influenceM: number,
): { score: number; zone?: PriorityZoneInput } {
  if (influenceM <= 0) return { score: 0 };
  let bestScore = 0;
  let bestZone: PriorityZoneInput | undefined;
  for (const zone of zones) {
    const distance = Math.max(0, zone.distanceM);
    if (distance >= influenceM) continue;
    const contribution = 100 * zone.weight * (1 - distance / influenceM);
    if (contribution > bestScore) {
      bestScore = contribution;
      bestZone = zone;
    }
  }
  return { score: roundHalfUp(clamp(bestScore, 0, 100), 2), zone: bestZone };
}

/** Five nearby reports fill the criterion. The subject report does not count. */
export function frequencyScore(activeReports: number): number {
  return Math.min(100, Math.max(0, activeReports - 1) * 20);
}

/**
 * Computes score, level and the auditable breakdown. The same values are
 * persisted in `reports.priority_breakdown` and returned by the API.
 */
export function computePriority(input: ComputePriorityInput): PriorityResult {
  const { config } = input;
  const severity = clamp(input.severity, 1, 3);
  const typeValue = roundHalfUp(clamp(input.typeWeight, 0, 100), 2);
  const s = severityScore(severity);
  const proximity = proximityScore(input.zones, config.zoneInfluenceM);
  const frequency = frequencyScore(input.activeReports);

  const weighted =
    config.weights.severity * s +
    config.weights.type * typeValue +
    config.weights.proximity * proximity.score +
    config.weights.frequency * frequency;

  const scoreBeforeFloor = roundHalfUp(weighted, 2);
  let level = resolveLevel(scoreBeforeFloor, config);
  let total = scoreBeforeFloor;
  let appliedFloor = false;

  if (input.stream === HAZARDOUS_STREAM && level === 'baja' && config.hazardFloor === 'media') {
    total = Math.max(total, config.mediaMin);
    level = 'media';
    appliedFloor = true;
  }

  const proximityBreakdown: PriorityProximityBreakdown =
    proximity.zone !== undefined && proximity.score > 0
      ? {
          score: proximity.score,
          weight: config.weights.proximity,
          zoneId: proximity.zone.id,
          zoneName: proximity.zone.name,
          zoneType: proximity.zone.type,
          distanceM: roundHalfUp(Math.max(0, proximity.zone.distanceM), 2),
        }
      : { score: proximity.score, weight: config.weights.proximity };

  const breakdown: PriorityBreakdown = {
    configVersion: config.configVersion,
    type: {
      categorySlug: input.categorySlug ?? '',
      stream: input.stream,
      value: typeValue,
      weight: config.weights.type,
    },
    severity: { value: severity, score: s, weight: config.weights.severity },
    proximity: proximityBreakdown,
    frequency: {
      activeReports: Math.max(1, Math.trunc(input.activeReports)),
      score: frequency,
      weight: config.weights.frequency,
    },
    total: roundHalfUp(total, 2),
    scoreBeforeFloor,
    level,
    appliedFloor,
  };

  return {
    score: breakdown.total,
    level,
    breakdown,
    scoreBeforeFloor,
    appliedFloor,
  };
}

/** Shape of the injected engine used by services and the job worker. */
export interface PriorityService {
  readonly config: PriorityConfig;
  compute(input: Omit<ComputePriorityInput, 'config'>): PriorityResult;
}

export function createPriorityService(config: PriorityConfig): PriorityService {
  return {
    config,
    compute: (input) => computePriority({ ...input, config }),
  };
}
