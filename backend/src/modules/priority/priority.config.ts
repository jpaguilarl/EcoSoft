/**
 * Priority engine configuration (D3).
 *
 * Every value is validated at process start. An invalid configuration refuses
 * to boot instead of silently producing inconsistent scores. Thresholds marked
 * TYPE_* only feed the catalog's "reference priority" (RF-10a); the score itself
 * uses ALTA_MIN/MEDIA_MIN.
 */
export type PriorityLevel = 'alta' | 'media' | 'baja';

export type HazardFloorMode = 'media' | 'none';

export interface PriorityWeights {
  readonly severity: number;
  readonly type: number;
  readonly proximity: number;
  readonly frequency: number;
}

export interface PriorityConfig {
  readonly weights: PriorityWeights;
  readonly radiusM: number;
  readonly windowDays: number;
  readonly zoneInfluenceM: number;
  readonly altaMin: number;
  readonly mediaMin: number;
  readonly typeAltaMin: number;
  readonly typeMediaMin: number;
  readonly hazardFloor: HazardFloorMode;
  readonly configVersion: number;
}

export const DEFAULT_PRIORITY_CONFIG: PriorityConfig = {
  weights: { severity: 0.4, type: 0, proximity: 0.3, frequency: 0.3 },
  radiusM: 50,
  windowDays: 30,
  zoneInfluenceM: 300,
  altaMin: 67,
  mediaMin: 34,
  typeAltaMin: 80,
  typeMediaMin: 55,
  hazardFloor: 'none',
  configVersion: 3,
};

const WEIGHT_SUM_TOLERANCE = 1e-9;

type EnvLike = Record<string, string | undefined>;

function readNumber(env: EnvLike, key: string, fallback: number): number {
  const raw = env[key];
  if (raw === undefined || raw.trim() === '') return fallback;
  const value = Number(raw);
  if (!Number.isFinite(value)) {
    throw new Error(`Invalid environment configuration:\n  - ${key}: must be a finite number`);
  }
  return value;
}

function assertBetween(name: string, value: number, min: number, max: number): void {
  if (value < min || value > max) {
    throw new Error(
      `Invalid environment configuration:\n  - ${name}: must be between ${min} and ${max}`,
    );
  }
}

/**
 * Parses and validates the PRIORITY_* variables. Throws a readable Error when
 * the weights do not sum to 1 (within 1e-9) or a threshold/radius is invalid.
 */
export function parsePriorityConfig(env: EnvLike = process.env): PriorityConfig {
  const weights: PriorityWeights = {
    severity: readNumber(env, 'PRIORITY_W_SEVERITY', DEFAULT_PRIORITY_CONFIG.weights.severity),
    type: readNumber(env, 'PRIORITY_W_TYPE', DEFAULT_PRIORITY_CONFIG.weights.type),
    proximity: readNumber(env, 'PRIORITY_W_PROXIMITY', DEFAULT_PRIORITY_CONFIG.weights.proximity),
    frequency: readNumber(env, 'PRIORITY_W_FREQUENCY', DEFAULT_PRIORITY_CONFIG.weights.frequency),
  };

  const config: PriorityConfig = {
    weights,
    radiusM: readNumber(env, 'PRIORITY_RADIUS_M', DEFAULT_PRIORITY_CONFIG.radiusM),
    windowDays: readNumber(env, 'PRIORITY_WINDOW_DAYS', DEFAULT_PRIORITY_CONFIG.windowDays),
    zoneInfluenceM: readNumber(
      env,
      'PRIORITY_ZONE_INFLUENCE_M',
      DEFAULT_PRIORITY_CONFIG.zoneInfluenceM,
    ),
    altaMin: readNumber(env, 'PRIORITY_ALTA_MIN', DEFAULT_PRIORITY_CONFIG.altaMin),
    mediaMin: readNumber(env, 'PRIORITY_MEDIA_MIN', DEFAULT_PRIORITY_CONFIG.mediaMin),
    typeAltaMin: readNumber(env, 'PRIORITY_TYPE_ALTA_MIN', DEFAULT_PRIORITY_CONFIG.typeAltaMin),
    typeMediaMin: readNumber(env, 'PRIORITY_TYPE_MEDIA_MIN', DEFAULT_PRIORITY_CONFIG.typeMediaMin),
    hazardFloor: (env.PRIORITY_HAZARD_FLOOR ??
      DEFAULT_PRIORITY_CONFIG.hazardFloor) as HazardFloorMode,
    configVersion: readNumber(
      env,
      'PRIORITY_CONFIG_VERSION',
      DEFAULT_PRIORITY_CONFIG.configVersion,
    ),
  };

  validatePriorityConfig(config);
  return config;
}

/** Validates a fully formed config; exported so tests can exercise it directly. */
export function validatePriorityConfig(config: PriorityConfig): void {
  const { weights } = config;
  const names: ReadonlyArray<keyof PriorityWeights> = [
    'severity',
    'type',
    'proximity',
    'frequency',
  ];
  for (const name of names) {
    assertBetween(`PRIORITY_W_${name.toUpperCase()}`, weights[name], 0, 1);
  }

  const sum = weights.severity + weights.type + weights.proximity + weights.frequency;
  if (Math.abs(sum - 1) > WEIGHT_SUM_TOLERANCE) {
    throw new Error(
      `Invalid environment configuration:\n  - PRIORITY_W_*: weights must sum to 1.0 (got ${sum})`,
    );
  }

  if (!Number.isInteger(config.radiusM) || config.radiusM <= 0) {
    throw new Error(
      'Invalid environment configuration:\n  - PRIORITY_RADIUS_M: must be a positive integer',
    );
  }
  if (!Number.isInteger(config.windowDays) || config.windowDays <= 0) {
    throw new Error(
      'Invalid environment configuration:\n  - PRIORITY_WINDOW_DAYS: must be a positive integer',
    );
  }
  if (!Number.isInteger(config.zoneInfluenceM) || config.zoneInfluenceM <= 0) {
    throw new Error(
      'Invalid environment configuration:\n  - PRIORITY_ZONE_INFLUENCE_M: must be a positive integer',
    );
  }

  assertBetween('PRIORITY_MEDIA_MIN', config.mediaMin, 0, 100);
  assertBetween('PRIORITY_ALTA_MIN', config.altaMin, 0, 100);
  if (config.mediaMin >= config.altaMin) {
    throw new Error(
      'Invalid environment configuration:\n  - PRIORITY_ALTA_MIN: must be greater than PRIORITY_MEDIA_MIN',
    );
  }

  assertBetween('PRIORITY_TYPE_MEDIA_MIN', config.typeMediaMin, 0, 100);
  assertBetween('PRIORITY_TYPE_ALTA_MIN', config.typeAltaMin, 0, 100);
  if (config.typeMediaMin >= config.typeAltaMin) {
    throw new Error(
      'Invalid environment configuration:\n  - PRIORITY_TYPE_ALTA_MIN: must be greater than PRIORITY_TYPE_MEDIA_MIN',
    );
  }

  if (config.hazardFloor !== 'media' && config.hazardFloor !== 'none') {
    throw new Error(
      'Invalid environment configuration:\n  - PRIORITY_HAZARD_FLOOR: must be "media" or "none"',
    );
  }

  if (!Number.isInteger(config.configVersion) || config.configVersion <= 0) {
    throw new Error(
      'Invalid environment configuration:\n  - PRIORITY_CONFIG_VERSION: must be a positive integer',
    );
  }
}

/** Reference priority for the catalog (RF-10a): derived only from type_weight. */
export function priorityReference(
  typeWeight: number,
  config: PriorityConfig = DEFAULT_PRIORITY_CONFIG,
): PriorityLevel {
  if (typeWeight >= config.typeAltaMin) return 'alta';
  if (typeWeight >= config.typeMediaMin) return 'media';
  return 'baja';
}
