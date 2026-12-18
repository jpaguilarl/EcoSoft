import { describe, expect, it } from 'vitest';
import {
  DEFAULT_PRIORITY_CONFIG,
  parsePriorityConfig,
  priorityReference,
  validatePriorityConfig,
  type PriorityConfig,
} from '../src/modules/priority/priority.config.js';
import {
  computePriority,
  frequencyScore,
  proximityScore,
  resolveLevel,
  severityScore,
  type PriorityZoneInput,
} from '../src/modules/priority/priority.service.js';

const config: PriorityConfig = {
  ...DEFAULT_PRIORITY_CONFIG,
  weights: { severity: 0.35, type: 0.25, proximity: 0.25, frequency: 0.15 },
  radiusM: 75,
  zoneInfluenceM: 500,
  altaMin: 70,
  mediaMin: 40,
  hazardFloor: 'media',
  configVersion: 2,
};

function baseInput(overrides: Partial<Parameters<typeof computePriority>[0]> = {}) {
  return {
    severity: 1,
    typeWeight: 0,
    stream: 'organico',
    categorySlug: 'organicos',
    zones: [] as PriorityZoneInput[],
    activeReports: 1,
    config,
    ...overrides,
  };
}

function zone(overrides: Partial<PriorityZoneInput> = {}): PriorityZoneInput {
  return {
    id: '00000000-0000-4000-8000-000000000001',
    name: 'Colegio San José',
    type: 'colegio',
    weight: 0.9,
    distanceM: 0,
    ...overrides,
  };
}

describe('health and environmental public weights', () => {
  it('applies each configured factor independently before adding the contributions', () => {
    const base = baseInput({ config: DEFAULT_PRIORITY_CONFIG });
    expect(computePriority(base).score).toBe(0);
    expect(computePriority({ ...base, typeWeight: 100 }).score).toBe(60);
    expect(computePriority({ ...base, zones: [zone({ weight: 1 })] }).score).toBe(20);
    expect(computePriority({ ...base, activeReports: 6 }).score).toBe(15);
    expect(computePriority({ ...base, severity: 3 }).score).toBe(5);
    expect(
      computePriority({
        ...base,
        typeWeight: 100,
        zones: [zone({ weight: 1 })],
        activeReports: 6,
        severity: 3,
      }),
    ).toMatchObject({ score: 100, level: 'alta' });
  });
});

describe('severity component', () => {
  it.each([
    [1, 0],
    [2, 50],
    [3, 100],
  ])('severity %i → %i', (severity, expected) => {
    expect(severityScore(severity)).toBe(expected);
    const result = computePriority(baseInput({ severity }));
    expect(result.breakdown.severity).toEqual({
      value: severity,
      score: expected,
      weight: 0.35,
    });
  });

  it('clamps values outside 1..3', () => {
    expect(severityScore(0)).toBe(0);
    expect(severityScore(4)).toBe(100);
  });
});

describe('proximity component', () => {
  it('distance 0 and zone border both score 100 at weight 1', () => {
    expect(proximityScore([zone({ weight: 1, distanceM: 0 })], 500).score).toBe(100);
    expect(proximityScore([zone({ weight: 1, distanceM: 0.0001 })], 500).score).toBe(100);
  });

  it('250 m from the edge halves the contribution', () => {
    expect(proximityScore([zone({ weight: 1, distanceM: 250 })], 500).score).toBe(50);
  });

  it('500 m is the influence boundary and scores 0', () => {
    expect(proximityScore([zone({ weight: 1, distanceM: 500 })], 500).score).toBe(0);
    expect(proximityScore([zone({ weight: 1, distanceM: 500.01 })], 500).score).toBe(0);
  });

  it('beyond 500 m has no effect', () => {
    expect(proximityScore([zone({ weight: 1, distanceM: 600 })], 500).score).toBe(0);
    expect(proximityScore([zone({ weight: 1, distanceM: 600 })], 500).zone).toBeUndefined();
  });

  it.each([
    [1, 100],
    [0.9, 90],
    [0.8, 80],
    [0.6, 60],
  ])('zone weight %s at the edge → %s', (weight, expected) => {
    expect(proximityScore([zone({ weight, distanceM: 0 })], 500).score).toBe(expected);
  });

  it('chooses the zone with the largest contribution, not the nearest one', () => {
    const result = proximityScore(
      [
        zone({ id: 'z1', name: 'Agua', type: 'cuerpo_agua', weight: 1, distanceM: 400 }),
        zone({ id: 'z2', name: 'Colegio', type: 'colegio', weight: 0.9, distanceM: 50 }),
        zone({ id: 'z3', name: 'Salud', type: 'centro_salud', weight: 0.8, distanceM: 0 }),
      ],
      500,
    );
    expect(result.score).toBe(81);
    expect(result.zone?.id).toBe('z2');
  });

  it('breaks exact ties by the first candidate (max is stable)', () => {
    const result = proximityScore(
      [zone({ id: 'a', weight: 0.8, distanceM: 0 }), zone({ id: 'b', weight: 0.8, distanceM: 0 })],
      500,
    );
    expect(result.zone?.id).toBe('a');
  });
});

describe('frequency component', () => {
  it.each([
    [1, 0],
    [2, 20],
    [3, 40],
    [5, 80],
    [6, 100],
    [10, 100],
  ])('%i active reports → %i', (activeReports, expected) => {
    expect(frequencyScore(activeReports)).toBe(expected);
    const result = computePriority(baseInput({ severity: 1, typeWeight: 0, activeReports }));
    expect(result.breakdown.frequency).toEqual({
      activeReports,
      score: expected,
      weight: 0.15,
    });
  });

  it('handles a zero count defensively', () => {
    expect(frequencyScore(0)).toBe(0);
  });
});

describe('level thresholds', () => {
  it.each([
    [0, 'baja'],
    [39.99, 'baja'],
    [40, 'media'],
    [69.99, 'media'],
    [70, 'alta'],
    [100, 'alta'],
  ] as const)('%s → %s', (score, expected) => {
    expect(resolveLevel(score, config)).toBe(expected);
  });

  it('39.99 computes a baja report', () => {
    const result = computePriority(
      baseInput({
        severity: 1,
        typeWeight: 100,
        stream: 'especial',
        zones: [zone({ weight: 1, distanceM: 200.2 })],
      }),
    );
    expect(result.breakdown.proximity.score).toBe(59.96);
    expect(result.score).toBe(39.99);
    expect(result.level).toBe('baja');
  });

  it('40 computes a media report', () => {
    const result = computePriority(
      baseInput({
        severity: 1,
        typeWeight: 100,
        stream: 'especial',
        zones: [zone({ weight: 0.6, distanceM: 0 })],
      }),
    );
    expect(result.score).toBe(40);
    expect(result.level).toBe('media');
  });

  it('69.99 computes a media report', () => {
    const result = computePriority(
      baseInput({
        severity: 3,
        typeWeight: 100,
        stream: 'especial',
        zones: [zone({ weight: 1, distanceM: 300.2 })],
      }),
    );
    expect(result.breakdown.proximity.score).toBe(39.96);
    expect(result.score).toBe(69.99);
    expect(result.level).toBe('media');
  });

  it('70 computes an alta report', () => {
    const result = computePriority(
      baseInput({
        severity: 3,
        typeWeight: 100,
        stream: 'especial',
        zones: [zone({ weight: 0.8, distanceM: 250 })],
      }),
    );
    expect(result.score).toBe(70);
    expect(result.level).toBe('alta');
  });
});

describe('golden example (§3.1)', () => {
  it('hazardous, severity high, school edge at 200 m and 3 active reports → 79.5 alta', () => {
    const result = computePriority({
      severity: 3,
      typeWeight: 100,
      stream: 'peligroso',
      categorySlug: 'peligrosos',
      zones: [
        zone({
          id: 'z-colegio',
          name: 'Colegio San José',
          type: 'colegio',
          weight: 0.9,
          distanceM: 200,
        }),
      ],
      activeReports: 3,
      config,
    });

    expect(result.score).toBe(79.5);
    expect(result.level).toBe('alta');
    expect(result.scoreBeforeFloor).toBe(79.5);
    expect(result.appliedFloor).toBe(false);
    expect(result.breakdown).toEqual({
      configVersion: 2,
      type: { categorySlug: 'peligrosos', stream: 'peligroso', value: 100, weight: 0.25 },
      severity: { value: 3, score: 100, weight: 0.35 },
      proximity: {
        score: 54,
        weight: 0.25,
        zoneId: 'z-colegio',
        zoneName: 'Colegio San José',
        zoneType: 'colegio',
        distanceM: 200,
      },
      frequency: { activeReports: 3, score: 40, weight: 0.15 },
      total: 79.5,
      scoreBeforeFloor: 79.5,
      level: 'alta',
      appliedFloor: false,
    });
  });

  it('paper with low severity, no zones and one report → 5.0 baja', () => {
    const result = computePriority(
      baseInput({
        severity: 1,
        typeWeight: 20,
        stream: 'aprovechable',
        categorySlug: 'papel',
      }),
    );
    expect(result.score).toBe(5);
    expect(result.level).toBe('baja');
  });
});

describe('hazard floor', () => {
  it('peligroso with severity 1, no zones and one report → 40 media with appliedFloor', () => {
    const result = computePriority(
      baseInput({
        severity: 1,
        typeWeight: 100,
        stream: 'peligroso',
        categorySlug: 'peligrosos',
      }),
    );

    expect(result.scoreBeforeFloor).toBe(25);
    expect(result.score).toBe(40);
    expect(result.level).toBe('media');
    expect(result.appliedFloor).toBe(true);
    expect(result.breakdown.scoreBeforeFloor).toBe(25);
    expect(result.breakdown.total).toBe(40);
    expect(result.breakdown.level).toBe('media');
    expect(result.breakdown.appliedFloor).toBe(true);
  });

  it('the floor never lowers an already higher score', () => {
    const result = computePriority(
      baseInput({
        severity: 3,
        typeWeight: 100,
        stream: 'peligroso',
        categorySlug: 'peligrosos',
      }),
    );
    expect(result.score).toBe(60);
    expect(result.appliedFloor).toBe(false);
  });

  it('the floor does not apply to non-hazardous streams', () => {
    const result = computePriority(
      baseInput({
        severity: 1,
        typeWeight: 20,
        stream: 'aprovechable',
        categorySlug: 'papel',
      }),
    );
    expect(result.score).toBe(5);
    expect(result.appliedFloor).toBe(false);
  });
});

describe('12-category golden table (severity 2, no zones, no recurrence)', () => {
  const weights: ReadonlyArray<[string, number, number]> = [
    ['peligrosos', 100, 42.5],
    ['electronicos', 90, 40],
    ['escombros', 85, 38.75],
    ['voluminosos', 70, 35],
    ['sanitarios', 65, 33.75],
    ['organicos', 60, 32.5],
    ['mixtos', 55, 31.25],
    ['plasticos', 40, 27.5],
    ['vidrio', 35, 26.25],
    ['metales', 30, 25],
    ['textiles_madera', 25, 23.75],
    ['papel', 20, 22.5],
  ];

  it.each(weights)('%s (T=%i) → %s', (slug, typeWeight, expected) => {
    const result = computePriority({
      severity: 2,
      typeWeight,
      stream: slug === 'peligrosos' ? 'peligroso' : 'aprovechable',
      categorySlug: slug,
      zones: [],
      activeReports: 1,
      config,
    });
    // 0.35 × 50 + 0.25 × T
    expect(result.score).toBe(expected);
    expect(result.breakdown.type.value).toBe(typeWeight);
    expect(result.breakdown.type.categorySlug).toBe(slug);
    expect(result.breakdown.proximity.score).toBe(0);
    expect(result.breakdown.frequency.score).toBe(0);
  });

  it('reference priority derives only from type_weight', () => {
    expect(priorityReference(100, config)).toBe('alta');
    expect(priorityReference(80, config)).toBe('alta');
    expect(priorityReference(79, config)).toBe('media');
    expect(priorityReference(55, config)).toBe('media');
    expect(priorityReference(54, config)).toBe('baja');
  });
});

describe('configuration validation', () => {
  it('rejects weights that do not sum to 1', () => {
    const invalid: PriorityConfig = {
      ...config,
      weights: { severity: 0.5, type: 0.25, proximity: 0.25, frequency: 0.15 },
    };
    expect(() => validatePriorityConfig(invalid)).toThrowError(/weights must sum to 1.0/);
    expect(() =>
      parsePriorityConfig({
        PRIORITY_W_SEVERITY: '0.50',
        PRIORITY_W_TYPE: '0.25',
        PRIORITY_W_PROXIMITY: '0.25',
        PRIORITY_W_FREQUENCY: '0.15',
      }),
    ).toThrowError(/weights must sum to 1.0/);
  });

  it('accepts weights that sum to 1 within 1e-9', () => {
    expect(() => validatePriorityConfig(config)).not.toThrow();
    expect(() =>
      parsePriorityConfig({
        PRIORITY_W_SEVERITY: '0.3500000001',
        PRIORITY_W_TYPE: '0.25',
        PRIORITY_W_PROXIMITY: '0.25',
        PRIORITY_W_FREQUENCY: '0.1499999999',
      }),
    ).not.toThrow();
  });

  it('rejects unordered thresholds and non-positive radii', () => {
    expect(() => validatePriorityConfig({ ...config, mediaMin: 70, altaMin: 60 })).toThrowError(
      /greater than PRIORITY_MEDIA_MIN/,
    );
    expect(() => validatePriorityConfig({ ...config, radiusM: 0 })).toThrowError(
      /PRIORITY_RADIUS_M/,
    );
    expect(() => validatePriorityConfig({ ...config, windowDays: -1 })).toThrowError(
      /PRIORITY_WINDOW_DAYS/,
    );
    expect(() =>
      validatePriorityConfig({ ...config, hazardFloor: 'invalid' as never }),
    ).toThrowError(/PRIORITY_HAZARD_FLOOR/);
  });

  it('parses defaults and exposes configVersion in the breakdown', () => {
    const parsed = parsePriorityConfig({});
    expect(parsed).toEqual(DEFAULT_PRIORITY_CONFIG);
    const result = computePriority(baseInput({ config: parsed }));
    expect(result.breakdown.configVersion).toBe(4);
  });

  it('uses exposure-based weights and the default thresholds for EcoSoft', () => {
    const current = DEFAULT_PRIORITY_CONFIG;
    const result = computePriority(
      baseInput({
        config: current,
        severity: 3,
        typeWeight: 100,
        zones: [zone({ weight: 1 })],
        activeReports: 6,
      }),
    );
    expect(result.score).toBe(100);
    expect(result.level).toBe('alta');
    expect(result.breakdown.type.weight).toBe(0.6);
    expect(result.breakdown.severity.weight).toBe(0.05);
    expect(result.breakdown.proximity.weight).toBe(0.2);
    expect(result.breakdown.frequency.weight).toBe(0.15);
    expect(resolveLevel(33.99, current)).toBe('baja');
    expect(resolveLevel(34, current)).toBe('media');
    expect(resolveLevel(67, current)).toBe('alta');
  });
});

describe('public-health weights', () => {
  it('keeps isolated paper low even when it is reported at maximum severity', () => {
    const common = { config: DEFAULT_PRIORITY_CONFIG, typeWeight: 20, categorySlug: 'papel' };
    expect(computePriority(baseInput({ ...common, severity: 1 })).score).toBe(12);
    expect(computePriority(baseInput({ ...common, severity: 3 }))).toMatchObject({
      score: 17,
      level: 'baja',
    });
  });

  it('prioritizes a hazardous report that overlaps a school even at minimum perceived severity', () => {
    expect(
      computePriority(
        baseInput({
          config: DEFAULT_PRIORITY_CONFIG,
          severity: 1,
          stream: 'peligroso',
          typeWeight: 100,
          zones: [zone({ weight: 0.9, distanceM: 0 })],
        }),
      ),
    ).toMatchObject({ score: 78, level: 'alta' });
  });
});

describe('breakdown contract', () => {
  it('has exactly the §3.3 keys', () => {
    const result = computePriority(baseInput());
    expect(Object.keys(result.breakdown).sort()).toEqual(
      [
        'appliedFloor',
        'configVersion',
        'frequency',
        'level',
        'proximity',
        'scoreBeforeFloor',
        'severity',
        'total',
        'type',
      ].sort(),
    );
    expect(Object.keys(result.breakdown.type).sort()).toEqual(
      ['categorySlug', 'stream', 'value', 'weight'].sort(),
    );
    expect(Object.keys(result.breakdown.severity).sort()).toEqual(
      ['value', 'score', 'weight'].sort(),
    );
    expect(Object.keys(result.breakdown.frequency).sort()).toEqual(
      ['activeReports', 'score', 'weight'].sort(),
    );
  });

  it('rounds half-up to two decimals', () => {
    const result = computePriority(
      baseInput({
        severity: 2,
        typeWeight: 55,
        zones: [zone({ weight: 0.9, distanceM: 133.333 })],
        activeReports: 2,
      }),
    );
    expect(Number.isInteger(result.score * 100)).toBe(true);
    expect(result.breakdown.proximity.distanceM).toBe(133.33);
  });
});
