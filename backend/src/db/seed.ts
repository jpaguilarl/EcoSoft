import { randomBytes, randomUUID } from 'node:crypto';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import sharp from 'sharp';
import { closeS3Client, ensureBucket } from './s3.js';
import { closePool, getPool } from './pool.js';
import { loadConfig } from '../config/env.js';
import { createLogger, silentLogger, type Logger } from '../lib/logger.js';
import { hashPassword } from '../modules/auth/password.js';
import { createPriorityService } from '../modules/priority/priority.service.js';
import { PgReportsRepository } from '../modules/reports/reports.repository.js';
import { createReportsService } from '../modules/reports/reports.service.js';
import { createStorageService } from '../modules/reports/storage.service.js';

interface WasteStreamSeed {
  readonly code: string;
  readonly name: string;
  readonly colorLabel: string;
  readonly colorToken: string;
  readonly description: string;
  readonly examples: readonly string[];
  readonly sortOrder: number;
}

interface CategorySeed {
  readonly slug: string;
  readonly name: string;
  readonly description: string;
  readonly examples: readonly string[];
  readonly stream: string;
  readonly iconKey: string;
  readonly defaultSeverity: number;
  readonly typeWeight: number;
  readonly handlingNote: string;
  readonly sortOrder: number;
}

interface UserSeed {
  readonly email: string;
  readonly displayName: string;
  readonly role: 'citizen' | 'municipal';
  readonly passwordVariable: string;
}

const WASTE_STREAMS: readonly WasteStreamSeed[] = [
  {
    code: 'aprovechable',
    name: 'Aprovechables',
    colorLabel: 'verde',
    colorToken: 'stream-green',
    description:
      'Residuos que pueden reincorporarse a un ciclo productivo mediante reciclaje o valorización.',
    examples: ['Papel y cartón', 'Vidrio', 'Plástico', 'Textiles', 'Madera', 'Cuero', 'Latas'],
    sortOrder: 1,
  },
  {
    code: 'no_aprovechable',
    name: 'No aprovechables',
    colorLabel: 'negro',
    colorToken: 'stream-black',
    description:
      'Residuos que no tienen un circuito de valorización y se disponen en relleno sanitario.',
    examples: ['Papel encerado o metalizado', 'Cerámicos', 'Colillas', 'Pañales'],
    sortOrder: 2,
  },
  {
    code: 'organico',
    name: 'Orgánicos',
    colorLabel: 'marrón',
    colorToken: 'stream-brown',
    description: 'Restos de alimentos y de poda que pueden compostarse o valorizarse.',
    examples: ['Restos de alimentos', 'Restos de poda', 'Hojarasca'],
    sortOrder: 3,
  },
  {
    code: 'peligroso',
    name: 'Peligrosos',
    colorLabel: 'rojo',
    colorToken: 'stream-red',
    description:
      'Residuos con riesgo para la salud o el ambiente que exigen un manejo diferenciado.',
    examples: ['Pilas', 'Lámparas y luminarias', 'Medicinas vencidas', 'Envases de plaguicidas'],
    sortOrder: 4,
  },
  {
    code: 'especial',
    name: 'Manejo especial',
    colorLabel: 'neutro',
    colorToken: 'stream-special',
    description:
      'RCD, voluminosos y RAEE: el DL 1278 les da un manejo distinto al circuito municipal de cuatro colores. La NTP 900.058 no les asigna color.',
    examples: ['RCD', 'Voluminosos', 'RAEE'],
    sortOrder: 5,
  },
];

const CATEGORIES: readonly CategorySeed[] = [
  {
    slug: 'peligrosos',
    name: 'Residuos peligrosos',
    description: 'Residuos con riesgo para la salud o el ambiente que exigen manejo diferenciado.',
    examples: ['Pilas', 'Lámparas y luminarias', 'Medicinas vencidas', 'Envases de plaguicidas'],
    stream: 'peligroso',
    iconKey: 'warning',
    defaultSeverity: 3,
    typeWeight: 100,
    handlingNote: 'No lo mezcles con otros residuos. Llévalo a un punto de acopio autorizado.',
    sortOrder: 1,
  },
  {
    slug: 'electronicos',
    name: 'Electrónicos (RAEE)',
    description:
      'Aparatos eléctricos y electrónicos en desuso con componentes recuperables y sustancias de riesgo.',
    examples: ['Celulares', 'Computadoras', 'Cables', 'Televisores'],
    stream: 'especial',
    iconKey: 'devices',
    defaultSeverity: 3,
    typeWeight: 90,
    handlingNote:
      'Separa los aparatos y cables de la basura común. Llévalos a un punto de recolección de aparatos eléctricos y electrónicos.',
    sortOrder: 2,
  },
  {
    slug: 'escombros',
    name: 'Escombros y construcción',
    description:
      'Restos de obra, demolición y remodelación que no van al circuito municipal de cuatro colores.',
    examples: ['Restos de obra', 'Cemento', 'Ladrillo', 'Concreto'],
    stream: 'especial',
    iconKey: 'construction',
    defaultSeverity: 3,
    typeWeight: 85,
    handlingNote:
      'Coordina su retiro con el servicio de manejo de RCD; no lo dejes en la vía pública.',
    sortOrder: 3,
  },
  {
    slug: 'voluminosos',
    name: 'Voluminosos',
    description: 'Muebles, colchones y objetos de gran tamaño que requieren recolección especial.',
    examples: ['Colchones', 'Muebles', 'Llantas'],
    stream: 'especial',
    iconKey: 'chair',
    defaultSeverity: 3,
    typeWeight: 70,
    handlingNote: 'Solicita la recolección especial; no los abandones en la calle.',
    sortOrder: 4,
  },
  {
    slug: 'sanitarios',
    name: 'Residuos sanitarios',
    description: 'Residuos de higiene personal y atención de salud que no son reciclables.',
    examples: ['Pañales', 'Toallas higiénicas', 'Colillas', 'Guantes', 'Mascarillas'],
    stream: 'no_aprovechable',
    iconKey: 'sanitizer',
    defaultSeverity: 2,
    typeWeight: 65,
    handlingNote:
      'Emparéjalos y deposítalos en la bolsa negra; nunca los mezcles con aprovechables.',
    sortOrder: 5,
  },
  {
    slug: 'organicos',
    name: 'Orgánicos',
    description: 'Restos de alimentos y de poda que pueden compostarse.',
    examples: ['Restos de comida', 'Poda', 'Hojarasca'],
    stream: 'organico',
    iconKey: 'compost',
    defaultSeverity: 2,
    typeWeight: 60,
    handlingNote: 'Sepáralos en la bolsa marrón y evita mezclarlos con plásticos.',
    sortOrder: 6,
  },
  {
    slug: 'mixtos',
    name: 'Residuos mixtos',
    description: 'Mezclas de residuos sin separar o materiales que no tienen un circuito claro.',
    examples: ['Mezcla sin separar', 'Cerámicos', 'Papel encerado o metalizado'],
    stream: 'no_aprovechable',
    iconKey: 'delete_sweep',
    defaultSeverity: 2,
    typeWeight: 55,
    handlingNote: 'Si puedes, separa antes de depositar; la mezcla reduce la recuperación.',
    sortOrder: 7,
  },
  {
    slug: 'plasticos',
    name: 'Plásticos y envases',
    description: 'Envases y objetos plásticos recuperables.',
    examples: ['Botellas', 'Envases', 'Bolsas', 'Empaques compuestos'],
    stream: 'aprovechable',
    iconKey: 'recycling',
    defaultSeverity: 2,
    typeWeight: 40,
    handlingNote: 'Límpialos y compáctalos para facilitar su reciclaje.',
    sortOrder: 8,
  },
  {
    slug: 'vidrio',
    name: 'Vidrio',
    description: 'Botellas y frascos de vidrio recuperables.',
    examples: ['Botellas', 'Frascos'],
    stream: 'aprovechable',
    iconKey: 'glass',
    defaultSeverity: 2,
    typeWeight: 35,
    handlingNote: 'Manipúlalos con cuidado; no mezcles vidrio roto con otros residuos.',
    sortOrder: 9,
  },
  {
    slug: 'metales',
    name: 'Metales y latas',
    description: 'Latas y piezas metálicas recuperables.',
    examples: ['Latas', 'Alambre', 'Piezas metálicas'],
    stream: 'aprovechable',
    iconKey: 'hardware',
    defaultSeverity: 2,
    typeWeight: 30,
    handlingNote: 'Enjuaga las latas y compáctalas.',
    sortOrder: 10,
  },
  {
    slug: 'textiles_madera',
    name: 'Textiles, madera y cuero',
    description: 'Ropa, textiles, madera limpia y cuero recuperables.',
    examples: ['Ropa', 'Trapos', 'Madera limpia', 'Cuero'],
    stream: 'aprovechable',
    iconKey: 'dry_cleaning',
    defaultSeverity: 1,
    typeWeight: 25,
    handlingNote: 'Dona lo que esté en buen estado; la madera debe estar libre de pinturas.',
    sortOrder: 11,
  },
  {
    slug: 'papel',
    name: 'Papel y cartón',
    description: 'Papel y cartón limpios y secos.',
    examples: ['Periódico', 'Cartón', 'Cuadernos', 'Papel de oficina'],
    stream: 'aprovechable',
    iconKey: 'description',
    defaultSeverity: 1,
    typeWeight: 20,
    handlingNote: 'Mantén el papel seco y plegado; no lo mezcles con residuos orgánicos.',
    sortOrder: 12,
  },
];

function demoPassword(variable: string): string {
  const value = process.env[variable]?.trim();
  if (!value) return randomBytes(24).toString('base64url');
  if (value.length < 8) throw new Error(`${variable} must contain at least 8 characters`);
  return value;
}

const USERS: readonly UserSeed[] = [
  {
    email: 'test@ecosoft.local',
    displayName: 'Ciudadano de prueba',
    role: 'citizen',
    passwordVariable: 'DEMO_CITIZEN_PASSWORD',
  },
  {
    email: 'entidad@ecosoft.local',
    displayName: 'Entidad Municipal',
    role: 'municipal',
    passwordVariable: 'DEMO_MUNICIPAL_PASSWORD',
  },
];

const DEMO_ZONE_NAME = 'Colegio San José (demo)';

interface DemoZoneSeed {
  readonly name: string;
  readonly type: 'colegio' | 'cuerpo_agua' | 'centro_salud';
  readonly latitudeOffset: number;
  readonly longitudeOffset: number;
  readonly radiusM: number;
  readonly weight: number;
}

const DEMO_ZONES: readonly DemoZoneSeed[] = [
  {
    name: DEMO_ZONE_NAME,
    type: 'colegio',
    latitudeOffset: 0.001,
    longitudeOffset: 0.002,
    radiusM: 80,
    weight: 0.9,
  },
  {
    name: 'Humedal La Conejera (demo)',
    type: 'cuerpo_agua',
    latitudeOffset: -0.0015,
    longitudeOffset: -0.002,
    radiusM: 150,
    weight: 1,
  },
  {
    name: 'Centro de Salud San Rafael (demo)',
    type: 'centro_salud',
    latitudeOffset: 0.0025,
    longitudeOffset: -0.001,
    radiusM: 60,
    weight: 0.8,
  },
];

interface DemoReportSeed {
  readonly clientUuid: string;
  readonly categorySlug: string;
  readonly severity: 1 | 2 | 3;
  readonly latitudeOffset: number;
  readonly longitudeOffset: number;
  readonly daysAgo: number;
  readonly notes: string;
  readonly status: 'pendiente' | 'en_atencion' | 'resuelto';
  readonly aiSuggested: boolean;
  readonly aiLabels: readonly { text: string; confidence: number }[];
}

/**
 * Fixed client UUIDs and offsets keep the demo reproducible. Reports cluster in
 * a few physical points so recurrence (RF-10b) is visible in the map.
 */
const DEMO_REPORTS: readonly DemoReportSeed[] = [
  {
    clientUuid: '11111111-1111-4111-8111-111111111111',
    categorySlug: 'peligrosos',
    severity: 3,
    latitudeOffset: 0.0004,
    longitudeOffset: 0.0004,
    daysAgo: 1,
    notes: 'Pilas y envases de plaguicidas frente al colegio (demo).',
    status: 'pendiente',
    aiSuggested: true,
    aiLabels: [
      { text: 'Battery', confidence: 0.91 },
      { text: 'Hazardous waste', confidence: 0.83 },
    ],
  },
  {
    clientUuid: '22222222-2222-4222-8222-222222222222',
    categorySlug: 'electronicos',
    severity: 2,
    latitudeOffset: 0.0004,
    longitudeOffset: 0.0006,
    daysAgo: 2,
    notes: 'Cables y un televisor viejo junto al contenedor (demo).',
    status: 'en_atencion',
    aiSuggested: true,
    aiLabels: [{ text: 'Electronic waste', confidence: 0.88 }],
  },
  {
    clientUuid: '33333333-3333-4333-8333-333333333333',
    categorySlug: 'escombros',
    severity: 3,
    latitudeOffset: 0.005,
    longitudeOffset: -0.004,
    daysAgo: 3,
    notes: 'Restos de obra en la esquina (demo).',
    status: 'pendiente',
    aiSuggested: false,
    aiLabels: [{ text: 'Debris', confidence: 0.79 }],
  },
  {
    clientUuid: '44444444-4444-4444-8444-444444444444',
    categorySlug: 'voluminosos',
    severity: 2,
    latitudeOffset: 0.006,
    longitudeOffset: 0.005,
    daysAgo: 4,
    notes: 'Colchón abandonado en el andén (demo).',
    status: 'resuelto',
    aiSuggested: true,
    aiLabels: [{ text: 'Mattress', confidence: 0.86 }],
  },
  {
    clientUuid: '55555555-5555-4555-8555-555555555555',
    categorySlug: 'sanitarios',
    severity: 2,
    latitudeOffset: -0.002,
    longitudeOffset: 0.001,
    daysAgo: 5,
    notes: 'Pañales y guantes en la zona verde (demo).',
    status: 'pendiente',
    aiSuggested: false,
    aiLabels: [{ text: 'Sanitary waste', confidence: 0.7 }],
  },
  {
    clientUuid: '66666666-6666-4666-8666-666666666666',
    categorySlug: 'organicos',
    severity: 1,
    latitudeOffset: -0.0018,
    longitudeOffset: -0.0022,
    daysAgo: 6,
    notes: 'Restos de poda acumulados junto al humedal (demo).',
    status: 'en_atencion',
    aiSuggested: true,
    aiLabels: [{ text: 'Organic waste', confidence: 0.92 }],
  },
  {
    clientUuid: '77777777-7777-4777-8777-777777777777',
    categorySlug: 'mixtos',
    severity: 2,
    latitudeOffset: 0.003,
    longitudeOffset: 0.0035,
    daysAgo: 8,
    notes: 'Bolsa mezclada sin separar (demo).',
    status: 'pendiente',
    aiSuggested: false,
    aiLabels: [{ text: 'Mixed waste', confidence: 0.65 }],
  },
  {
    clientUuid: '88888888-8888-4888-8888-888888888888',
    categorySlug: 'plasticos',
    severity: 2,
    latitudeOffset: 0.01,
    longitudeOffset: 0.008,
    daysAgo: 10,
    notes: 'Botellas y empaques acumulados lejos de zonas sensibles (demo).',
    status: 'pendiente',
    aiSuggested: true,
    aiLabels: [{ text: 'Plastic bottle', confidence: 0.9 }],
  },
  {
    clientUuid: '99999999-9999-4999-8999-999999999999',
    categorySlug: 'vidrio',
    severity: 1,
    latitudeOffset: 0.011,
    longitudeOffset: 0.009,
    daysAgo: 12,
    notes: 'Frascos de vidrio en el parque (demo).',
    status: 'resuelto',
    aiSuggested: false,
    aiLabels: [{ text: 'Glass', confidence: 0.81 }],
  },
  {
    clientUuid: 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa',
    categorySlug: 'metales',
    severity: 1,
    latitudeOffset: 0.0005,
    longitudeOffset: 0.0003,
    daysAgo: 14,
    notes: 'Latas y alambre en el punto de reciclaje (demo).',
    status: 'en_atencion',
    aiSuggested: true,
    aiLabels: [{ text: 'Metal can', confidence: 0.77 }],
  },
  {
    clientUuid: 'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb',
    categorySlug: 'textiles_madera',
    severity: 1,
    latitudeOffset: 0.002,
    longitudeOffset: -0.0018,
    daysAgo: 18,
    notes: 'Ropa y madera limpia para aprovechamiento (demo).',
    status: 'pendiente',
    aiSuggested: false,
    aiLabels: [{ text: 'Textile', confidence: 0.6 }],
  },
  {
    clientUuid: 'cccccccc-cccc-4ccc-8ccc-cccccccccccc',
    categorySlug: 'papel',
    severity: 1,
    latitudeOffset: 0.0105,
    longitudeOffset: 0.0085,
    daysAgo: 24,
    notes: 'Cartón y periódico mojados (demo).',
    status: 'pendiente',
    aiSuggested: true,
    aiLabels: [{ text: 'Cardboard', confidence: 0.85 }],
  },
];

const DEMO_IMAGE_COLORS = [
  '#2f6f4e',
  '#495057',
  '#6b4423',
  '#8c1c13',
  '#2b2d42',
  '#6c757d',
  '#7f5539',
  '#1d3557',
  '#3a5a40',
  '#5c677d',
  '#7251b5',
  '#b08968',
];

export interface SeedSummary {
  readonly wasteStreams: number;
  readonly categories: number;
  readonly usersCreated: number;
  readonly usersExisting: number;
  readonly demoZonesCreated: number;
  readonly demoReportsCreated: number;
  readonly demoSeeded: boolean;
}

interface SeedCenter {
  readonly latitude: number;
  readonly longitude: number;
}

function readSeedCenter(): SeedCenter {
  const latitude = Number(process.env.SEED_CENTER_LAT ?? '4.7110');
  const longitude = Number(process.env.SEED_CENTER_LNG ?? '-74.0721');
  if (!Number.isFinite(latitude) || latitude < -90 || latitude > 90) {
    throw new Error('SEED_CENTER_LAT must be a latitude between -90 and 90');
  }
  if (!Number.isFinite(longitude) || longitude < -180 || longitude > 180) {
    throw new Error('SEED_CENTER_LNG must be a longitude between -180 and 180');
  }
  return { latitude, longitude };
}

async function placeholderJpeg(index: number, label: string): Promise<Buffer> {
  const color = DEMO_IMAGE_COLORS[index % DEMO_IMAGE_COLORS.length] ?? '#2f6f4e';
  const svg = Buffer.from(
    `<svg width="960" height="720" xmlns="http://www.w3.org/2000/svg">
       <rect width="960" height="720" fill="${color}"/>
       <circle cx="760" cy="170" r="120" fill="#ffffff" fill-opacity="0.12"/>
       <rect x="0" y="560" width="960" height="160" fill="#000000" fill-opacity="0.35"/>
       <text x="60" y="620" font-family="DejaVu Sans, Arial" font-size="44" fill="#ffffff">EcoSoft demo #${index + 1}</text>
       <text x="60" y="680" font-family="DejaVu Sans, Arial" font-size="30" fill="#e9ecef">${label}</text>
     </svg>`,
  );
  return sharp(svg).jpeg({ quality: 88 }).toBuffer();
}

/**
 * Idempotent development seed:
 * - catalog values are upserted (the seed is the source of truth),
 * - users are never overwritten (existing passwords are preserved),
 * - demo zones/reports are created only when the demo marker zone is absent,
 * - demo images are uploaded as valid EXIF-free JPEGs before report creation.
 */
export async function seedDatabase(): Promise<SeedSummary> {
  const client = await getPool().connect();
  let usersCreated = 0;
  let usersExisting = 0;

  try {
    await client.query('BEGIN');

    for (const stream of WASTE_STREAMS) {
      await client.query(
        `INSERT INTO waste_streams (code, name, color_label, color_token, description, examples, sort_order)
         VALUES ($1, $2, $3, $4, $5, $6, $7)
         ON CONFLICT (code) DO UPDATE
           SET name = EXCLUDED.name,
               color_label = EXCLUDED.color_label,
               color_token = EXCLUDED.color_token,
               description = EXCLUDED.description,
               examples = EXCLUDED.examples,
               sort_order = EXCLUDED.sort_order`,
        [
          stream.code,
          stream.name,
          stream.colorLabel,
          stream.colorToken,
          stream.description,
          stream.examples,
          stream.sortOrder,
        ],
      );
    }

    for (const category of CATEGORIES) {
      await client.query(
        `INSERT INTO categories
           (slug, name, description, examples, stream, icon_key, default_severity,
            type_weight, handling_note, sort_order)
         VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9, $10)
         ON CONFLICT (slug) DO UPDATE
           SET name = EXCLUDED.name,
               description = EXCLUDED.description,
               examples = EXCLUDED.examples,
               stream = EXCLUDED.stream,
               icon_key = EXCLUDED.icon_key,
               default_severity = EXCLUDED.default_severity,
               type_weight = EXCLUDED.type_weight,
               handling_note = EXCLUDED.handling_note,
               sort_order = EXCLUDED.sort_order`,
        [
          category.slug,
          category.name,
          category.description,
          category.examples,
          category.stream,
          category.iconKey,
          category.defaultSeverity,
          category.typeWeight,
          category.handlingNote,
          category.sortOrder,
        ],
      );
    }

    for (const user of USERS) {
      // Never rewrite a password for an existing user.
      const existing = await client.query<{ id: string }>(`SELECT id FROM users WHERE email = $1`, [
        user.email,
      ]);
      if (existing.rowCount !== 0) {
        usersExisting += 1;
        continue;
      }
      const passwordHash = await hashPassword(demoPassword(user.passwordVariable));
      await client.query(
        `INSERT INTO users (email, password_hash, display_name, role)
         VALUES ($1, $2, $3, $4)`,
        [user.email, passwordHash, user.displayName, user.role],
      );
      usersCreated += 1;
    }

    // Never touch passwords, but make sure the seed users can log in.
    await client.query(
      `UPDATE users SET is_active = true
       WHERE email = ANY($1) AND NOT is_active`,
      [USERS.map((user) => user.email)],
    );

    await client.query(`
      INSERT INTO reward_products (id, name, category, cost, stock) VALUES
        ('e5000000-0000-4000-8000-000000000001', 'Bebida de muestra (demo)', 'comida', 100, 5),
        ('e5000000-0000-4000-8000-000000000002', 'Entrada cultural de muestra (demo)', 'entretenimiento', 200, 5)
      ON CONFLICT (id) DO NOTHING
    `);

    await client.query('COMMIT');
  } catch (error) {
    await client.query('ROLLBACK');
    throw error;
  } finally {
    client.release();
  }

  const demo = await seedDemoData(readSeedCenter(), USERS);

  return {
    wasteStreams: WASTE_STREAMS.length,
    categories: CATEGORIES.length,
    usersCreated,
    usersExisting,
    demoZonesCreated: demo.zonesCreated,
    demoReportsCreated: demo.reportsCreated,
    demoSeeded: demo.seeded,
  };
}

interface DemoSeedResult {
  readonly seeded: boolean;
  readonly zonesCreated: number;
  readonly reportsCreated: number;
}

async function seedDemoData(
  center: SeedCenter,
  users: readonly UserSeed[],
): Promise<DemoSeedResult> {
  const marker = await getPool().query<{ id: string }>(
    `SELECT id FROM sensitive_zones WHERE name = $1`,
    [DEMO_ZONE_NAME],
  );
  if (marker.rowCount !== 0) {
    return { seeded: false, zonesCreated: 0, reportsCreated: 0 };
  }

  const userRows = await getPool().query<{ id: string; email: string; role: string }>(
    `SELECT id, email, role::text AS role FROM users WHERE email = ANY($1)`,
    [users.map((user) => user.email)],
  );
  const citizen = userRows.rows.find((row) => row.email === 'test@ecosoft.local');
  const municipal = userRows.rows.find((row) => row.email === 'entidad@ecosoft.local');
  if (citizen === undefined || municipal === undefined) {
    throw new Error('Seed users are missing; cannot create demo data');
  }

  for (const zone of DEMO_ZONES) {
    await getPool().query(
      `INSERT INTO sensitive_zones (name, type, center, radius_m, weight, created_by)
       VALUES ($1, $2, ST_SetSRID(ST_MakePoint($4, $3), 4326)::geography, $5, $6, $7)`,
      [
        zone.name,
        zone.type,
        center.latitude + zone.latitudeOffset,
        center.longitude + zone.longitudeOffset,
        zone.radiusM,
        zone.weight,
        municipal.id,
      ],
    );
  }

  // The bucket may not exist in a fresh environment; creating it is idempotent.
  await ensureBucket();
  const config = loadConfig();
  const storage = createStorageService(config);
  const priority = createPriorityService(config.priority);
  const logger: Logger = config.isTest ? silentLogger() : createLogger(config);
  const reportsService = createReportsService({
    repository: new PgReportsRepository(priority),
    storage,
    priority,
    logger,
  });

  const categoryRows = await getPool().query<{ id: number; slug: string }>(
    `SELECT id, slug FROM categories WHERE slug = ANY($1)`,
    [[...new Set(DEMO_REPORTS.map((report) => report.categorySlug))]],
  );
  const categoryIdBySlug = new Map(categoryRows.rows.map((row) => [row.slug, row.id]));

  let reportsCreated = 0;
  for (const [index, demo] of DEMO_REPORTS.entries()) {
    const categoryId = categoryIdBySlug.get(demo.categorySlug);
    if (categoryId === undefined) {
      throw new Error(`Demo category ${demo.categorySlug} is missing`);
    }

    const imageKey = `reports/${citizen.id}/${randomUUID()}.jpg`;
    const image = await placeholderJpeg(index, demo.categorySlug);
    await storage.put(imageKey, image, 'image/jpeg');

    const capturedAt = new Date(Date.now() - demo.daysAgo * 24 * 60 * 60 * 1000);
    const outcome = await reportsService.create(citizen.id, {
      clientUuid: demo.clientUuid,
      categoryId,
      imageKey,
      latitude: center.latitude + demo.latitudeOffset,
      longitude: center.longitude + demo.longitudeOffset,
      accuracyM: 6 + (index % 5),
      capturedAt: capturedAt.toISOString(),
      severity: demo.severity,
      notes: demo.notes,
      aiLabels: demo.aiLabels,
      aiSuggested: demo.aiSuggested,
    });
    if (outcome.created) reportsCreated += 1;

    if (demo.status !== 'pendiente') {
      await reportsService.changeStatus(outcome.report.id, municipal.id, {
        status: 'en_atencion',
        note: 'Brigada asignada (demo).',
      });
    }
    if (demo.status === 'resuelto') {
      await reportsService.changeStatus(outcome.report.id, municipal.id, {
        status: 'resuelto',
        note: 'Punto limpio (demo).',
      });
    }
  }

  return { seeded: true, zonesCreated: DEMO_ZONES.length, reportsCreated };
}

function isMainModule(): boolean {
  const entry = process.argv[1];
  return entry !== undefined && path.resolve(entry) === fileURLToPath(import.meta.url);
}

if (isMainModule()) {
  seedDatabase()
    .then((summary) => {
      console.log(
        [
          'Seed complete:',
          `  waste_streams: ${summary.wasteStreams} upserted`,
          `  categories:    ${summary.categories} upserted`,
          `  users:         ${summary.usersCreated} created, ${summary.usersExisting} already present`,
          summary.demoSeeded
            ? `  demo:          ${summary.demoZonesCreated} zones and ${summary.demoReportsCreated} reports created`
            : '  demo:          already present (marker zone found, nothing to do)',
          '  demo accounts: test@ecosoft.local (citizen), entidad@ecosoft.local (municipal)',
        ].join('\n'),
      );
    })
    .catch((error: unknown) => {
      console.error(error instanceof Error ? error.message : String(error));
      process.exitCode = 1;
    })
    .finally(() => {
      closeS3Client();
      void closePool();
    });
}
