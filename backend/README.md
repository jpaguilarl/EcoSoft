# EcoSoft · Backend (D1–D3, D7–D9)

Express 5 + TypeScript 5 API for EcoSoft. D1 shipped the foundations:
validated configuration, structured logging, RFC 9457 errors, OpenAPI 3.1 at
`/docs`, liveness/readiness probes, PostgreSQL/PostGIS migrations, MinIO storage
bootstrap and CI. D2 added identity and access (local/Google sign-in, rotating
refresh tokens, roles). D3 added the full reporting backend: normative catalog,
presigned uploads with sharp sanitization, authenticated media proxy, report
CRUD, audited status changes, recurrence clusters and the configurable priority
engine with sensitive zones. D7 added the municipal prioritized inbox and
zone administration. D8 added the in-app notification inbox and the FCM outbox
(push optional). D9 added account deletion, deployment configuration and the
release hardening.

The Android client is documented in `../android/README.md`; local and Render
deployment steps live in `../plan/render-deployment.md`.

---

## Requirements

| Tool                    | Version                                                 |
| ----------------------- | ------------------------------------------------------- |
| Node.js                 | 22 LTS (`.nvmrc` not required; `engines` enforces >=22) |
| npm                     | 10+                                                     |
| Docker Engine + Compose | v2+ (PostGIS and MinIO containers)                      |

PostgreSQL 16 + PostGIS 3.4 and an S3-compatible server are provided by
`docker-compose.yml` at the repository root. You do not need local installs.

> **Container image note:** official `minio/minio` and `minio/mc` images are not
> publicly pullable from this environment. Compose therefore defaults to the
> compatible `alpine/minio` server build and bootstraps the bucket with
> `amazon/aws-cli`. Override `MINIO_IMAGE` / `MINIO_INIT_IMAGE` if the official
> images become available. The S3 API and credentials are identical.
>
> **Port note:** the database publishes `${POSTGRES_PORT:-5432}`. If a host
> PostgreSQL already owns 5432, start Compose with `POSTGRES_PORT=5433` and use
> the matching port in `DATABASE_URL` (see Troubleshooting).

## Quick start

From the **repository root**:

```bash
docker compose up -d          # PostgreSQL/PostGIS + MinIO + bucket bootstrap
docker compose ps             # wait for both services to be "healthy"
```

From `backend/`:

```bash
cp .env.example .env          # local values, never commit .env
npm install                   # or npm ci for a clean lockfile install
npm run db:create             # create the database if it does not exist
npm run db:migrate            # apply migrations/*.sql
npm run db:seed               # catalog + test users (idempotent)
npm run storage:init          # create the ecosoft-dev bucket (idempotent)
npm run dev                   # http://localhost:3000
```

Verify:

```bash
curl -i http://localhost:3000/healthz
curl -i http://localhost:3000/readyz
curl -s http://localhost:3000/openapi.json | head
open http://localhost:3000/docs
```

Production-shaped run:

```bash
npm run build
npm start
```

### Render

The repo includes a free-plan `render.yaml` (web service + Postgres) and a
complete publishing runbook: [`../plan/render-deployment.md`](../plan/render-deployment.md).
Cloudflare R2 provides the S3-compatible bucket; migrations and the demo seed
run from a workstation with the external database URL (Render free has no shell
or pre-deploy command). Account deletion is documented in the OpenAPI path
`DELETE /v1/me`.

## Scripts

| Script                            | Description                                                        |
| --------------------------------- | ------------------------------------------------------------------ |
| `npm run dev`                     | `tsx watch` on `src/server.ts` (pretty logs in development).       |
| `npm run build`                   | Compile `src/` to `dist/` with `tsc`.                              |
| `npm start`                       | Run the compiled server (`node dist/server.js`).                   |
| `npm run typecheck`               | Strict typecheck of `src/` and `test/`.                            |
| `npm run lint`                    | ESLint flat config, zero warnings allowed.                         |
| `npm run format` / `format:check` | Prettier write / verify.                                           |
| `npm run test`                    | Vitest + Supertest (hermetic; no DB/MinIO required).               |
| `npm run test:coverage`           | Tests with V8 coverage thresholds.                                 |
| `npm run db:create`               | Create the database from `DATABASE_URL` if absent.                 |
| `npm run db:migrate`              | Apply pending SQL migrations.                                      |
| `npm run db:seed`                 | Idempotent seed: catalog, users, 3 zones and 12 demo reports.      |
| `npm run db:reset`                | **Destructive**: drop, recreate, migrate and seed.                 |
| `npm run db:recompute`            | Recompute active priorities (`-- --category=slug`, `--batch=500`). |
| `npm run storage:init`            | Create the configured bucket if missing.                           |
| `npm run storage:cleanup`         | Delete orphan uploads older than 24 h (`-- --dry-run`).            |

## Environment variables

Copy `.env.example` to `.env`. The process fails fast with a readable message if
anything required is missing or invalid; secret values never appear in errors.

| Variable                              | Required | Default                 | Notes                                                                                    |
| ------------------------------------- | -------- | ----------------------- | ---------------------------------------------------------------------------------------- |
| `NODE_ENV`                            | no       | `development`           | `development`, `test`, `production`.                                                     |
| `PORT`                                | no       | `3000`                  | HTTP port.                                                                               |
| `DATABASE_URL`                        | **yes**  | —                       | `postgres://` or `postgresql://` URL.                                                    |
| `JWT_SECRET`                          | **yes**  | —                       | Minimum 32 characters.                                                                   |
| `S3_ENDPOINT`                         | **yes**  | —                       | MinIO locally, R2/S3 in production.                                                      |
| `S3_REGION`                           | no       | `us-east-1`             |                                                                                          |
| `S3_ACCESS_KEY`                       | **yes**  | —                       |                                                                                          |
| `S3_SECRET_KEY`                       | **yes**  | —                       |                                                                                          |
| `S3_BUCKET`                           | **yes**  | —                       | `ecosoft-dev` locally.                                                                   |
| `PUBLIC_BASE_URL`                     | no       | `http://localhost:3000` | OpenAPI `servers[].url`; no trailing slash.                                              |
| `LOG_LEVEL`                           | no       | `info`                  | `trace`…`fatal`, or `silent`.                                                            |
| `CORS_ORIGINS`                        | no       | `http://localhost:3000` | Comma-separated allowlist; `*` is rejected.                                              |
| `GOOGLE_WEB_CLIENT_ID`                | no       | _(empty)_               | Google OAuth **Web** client ID used to verify ID tokens. Empty disables Google sign-in.  |
| `PRIORITY_W_SEVERITY`                 | no       | `0.35`                  | Priority weight. All four weights must sum to 1.0 (±1e-9).                               |
| `PRIORITY_W_TYPE`                     | no       | `0.25`                  | Weight of the category `type_weight`.                                                    |
| `PRIORITY_W_PROXIMITY`                | no       | `0.25`                  | Weight of the nearest sensitive zone.                                                    |
| `PRIORITY_W_FREQUENCY`                | no       | `0.15`                  | Weight of recurrence.                                                                    |
| `PRIORITY_RADIUS_M`                   | no       | `75`                    | Frequency radius (metres).                                                               |
| `PRIORITY_WINDOW_DAYS`                | no       | `30`                    | Frequency window (days).                                                                 |
| `PRIORITY_ZONE_INFLUENCE_M`           | no       | `500`                   | Zone influence beyond its edge (metres).                                                 |
| `PRIORITY_ALTA_MIN`                   | no       | `70`                    | Score ≥ this → `alta` (must exceed `MEDIA_MIN`).                                         |
| `PRIORITY_MEDIA_MIN`                  | no       | `40`                    | Score ≥ this → `media`.                                                                  |
| `PRIORITY_TYPE_ALTA_MIN`              | no       | `80`                    | Catalog reference priority: type_weight ≥ this → `alta` (RF-10a).                        |
| `PRIORITY_TYPE_MEDIA_MIN`             | no       | `55`                    | Catalog reference priority: type_weight ≥ this → `media`.                                |
| `PRIORITY_HAZARD_FLOOR`               | no       | `media`                 | `media` raises a low-severity `peligroso` report to the media floor.                     |
| `PRIORITY_CONFIG_VERSION`             | no       | `2`                     | Stored in every breakdown; bump when weights/type catalog change.                        |
| `SEED_CENTER_LAT` / `SEED_CENTER_LNG` | no       | `4.7110` / `-74.0721`   | Demo zone/report center (Bogotá). Seed only.                                             |
| `DEMO_CITIZEN_PASSWORD`               | no       | _(random)_              | Password for `test@ecosoft.local` when running `db:seed` (≥ 8 characters).               |
| `DEMO_MUNICIPAL_PASSWORD`             | no       | _(random)_              | Password for `entidad@ecosoft.local` when running `db:seed`.                             |
| `PUSH_DISABLED`                       | no       | `false`                 | `true` drains the notification outbox without calling FCM; the in-app inbox still works. |
| `FIREBASE_SERVICE_ACCOUNT_JSON`       | no       | _(empty)_               | Firebase service-account JSON (raw or base64). Empty disables real push.                 |

Compose also reads `POSTGRES_USER`, `POSTGRES_PASSWORD`, `POSTGRES_DB`,
`POSTGRES_PORT`, `MINIO_ROOT_USER`, `MINIO_ROOT_PASSWORD`, `MINIO_PORT`,
`MINIO_CONSOLE_PORT`, `MINIO_IMAGE`, `MINIO_INIT_IMAGE` and `S3_BUCKET`. Keep
the MinIO credentials aligned with `S3_ACCESS_KEY` / `S3_SECRET_KEY`, and the
Compose port aligned with `DATABASE_URL`.

Native Android clients do not send an `Origin` header and are therefore allowed;
the allowlist only governs browser clients.

## Endpoints

| Endpoint                                 | Purpose                                                                                                                                 |
| ---------------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------- |
| `GET /healthz`                           | Liveness. Always `200 { "status": "ok" }` while the process runs.                                                                       |
| `GET /readyz`                            | Readiness. `200` when PostgreSQL and storage respond, `503` otherwise. Includes per-component `status` and `latencyMs`.                 |
| `GET /openapi.json`                      | Generated OpenAPI 3.1 document.                                                                                                         |
| `GET /docs`                              | Scalar API reference. Assets are served locally from the npm package: **no CDN**.                                                       |
| `POST /v1/auth/*`                        | D2 authentication: `register`, `login`, `google`, `refresh`, `logout` (see below).                                                      |
| `GET/PATCH /v1/me`                       | D2 profile shell.                                                                                                                       |
| `GET /v1/admin/ping`                     | Kept for D2 compatibility: municipal-role authorization probe.                                                                          |
| `GET /v1/categories`                     | D3 catalog: 12 active categories with stream, examples, `typeWeight`, `referencePriority` and `handlingNote`.                           |
| `GET /v1/streams`                        | D3 catalog: 5 normative streams (DL 1278 / NTP 900.058:2019).                                                                           |
| `POST /v1/uploads`                       | D3 presigned upload (citizen). 5-minute PUT URL, JPEG/PNG/WebP ≤ 8 MB, key `reports/{userId}/{uuid}.{ext}`.                             |
| `POST /v1/reports`                       | D3 create report (citizen). Sanitizes the image, clusters, computes priority transactionally, writes history. 200 on idempotent replay. |
| `GET /v1/reports`                        | D3 map/list with bbox, priority, status, category, stream, dates, mine, sort and pagination. Max 500 map rows.                          |
| `GET /v1/reports/mine`                   | D3 own reports (forced `mine=true`, recent order).                                                                                      |
| `GET /v1/reports/{id}`                   | D3 detail. Notes/history only for the owner or municipal.                                                                               |
| `GET /v1/reports/{id}/history`           | D3 status timeline (owner or municipal).                                                                                                |
| `PATCH /v1/reports/{id}/status`          | D3 audited status change (municipal). 409 on stale `expectedStatus`, 422 on invalid transition.                                         |
| `GET /v1/zones`                          | D3 active sensitive zones (`bbox` or `near=lat,lng,radiusM`).                                                                           |
| `POST /v1/zones`                         | D3 create zone (municipal); weight derived from type; queues `zone_recompute`.                                                          |
| `PATCH/DELETE /v1/zones/{id}`            | D3 update/soft-delete (municipal); geometry/type changes queue recomputation.                                                           |
| `GET /v1/recycling-points`               | Active recycling points (`bbox`, `near=lat,lng,radiusM`, `stream`, `categoryId`). Any authenticated role.                               |
| `POST /v1/recycling-points`              | Create point (municipal). Materials reference catalog stream codes and category IDs.                                                    |
| `PATCH/DELETE /v1/recycling-points/{id}` | Update/soft-delete point (municipal). No priority recomputation.                                                                        |
| `GET /v1/media/{key}`                    | D3 authenticated image proxy under `reports/`, ETag + `Cache-Control: private, max-age=86400`.                                          |

Every response carries `X-Request-Id`. A caller-supplied value is echoed only if it
matches `[A-Za-z0-9._:-]{1,128}`; otherwise a UUID v4 is generated.

Errors are RFC 9457 problem documents with
`{ type, title, status, detail, code, traceId, errors? }` and
`Content-Type: application/problem+json`. D1 codes: `VALIDATION_ERROR`,
`UNAUTHORIZED`, `FORBIDDEN`, `NOT_FOUND`, `CONFLICT`, `RATE_LIMITED`,
`INTERNAL`. D2 adds `EMAIL_TAKEN`, `INVALID_CREDENTIALS`, `ACCOUNT_DISABLED`,
`ACCOUNT_LINK_REQUIRED`, `TOKEN_REUSED`, `SESSION_EXPIRED`,
`INVALID_REFRESH_TOKEN`, `INVALID_GOOGLE_TOKEN`, `EMAIL_NOT_VERIFIED`. D3 adds
`INVALID_IMAGE_KEY` (400), `IMAGE_NOT_FOUND` (404), `INVALID_IMAGE` (422),
`CATEGORY_INACTIVE` (422), `STATUS_CONFLICT` (409), `INVALID_TRANSITION` (422),
`ZONE_NOT_FOUND` (404), `UPLOAD_TOO_LARGE` (413) and
`UNSUPPORTED_MEDIA_TYPE` (415). Recycling points add
`RECYCLING_POINT_NOT_FOUND` (404). Stack traces are logged but never returned.
JSON bodies are limited to 1 MB (images never pass through JSON: they are PUT
directly to object storage with a presigned URL).

## Authentication (D2)

### Sessions at a glance

| Token         | Format                                           | Lifetime                  | Storage                                                               |
| ------------- | ------------------------------------------------ | ------------------------- | --------------------------------------------------------------------- |
| Access token  | HS256 JWT (`iss=ecosoft`, `aud=ecosoft-android`) | 15 min (`expiresIn: 900`) | Memory only on the client; sent as `Authorization: Bearer`.           |
| Refresh token | Opaque 32 random bytes, base64url (43 chars)     | 30 days                   | Encrypted storage (Android Keystore). Server stores **SHA-256 only**. |

Verification accepts 60 s of clock skew. `JWT_SECRET` (≥32 chars) is validated
at boot; rotate it by redeploying with a new value — clients simply re-login
when their next refresh fails.

### Endpoints

| Endpoint                 | Body                                                 | Success                                           | Errors                                                                                                                                           |
| ------------------------ | ---------------------------------------------------- | ------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------ |
| `POST /v1/auth/register` | `{ email, password, displayName, acceptedPrivacy }`  | `201` session                                     | `409 EMAIL_TAKEN`, `422 VALIDATION_ERROR` (weak password, consent false, unknown fields), `429 RATE_LIMITED`                                     |
| `POST /v1/auth/login`    | `{ email, password }`                                | `200` session                                     | `401 INVALID_CREDENTIALS` (generic: unknown email, wrong password and Google-only accounts are indistinguishable), `403 ACCOUNT_DISABLED`, `429` |
| `POST /v1/auth/google`   | `{ idToken }`                                        | `200` session (existing), `201` session (created) | `401 INVALID_GOOGLE_TOKEN`, `401 EMAIL_NOT_VERIFIED`, `409 ACCOUNT_LINK_REQUIRED`, `429`, `500` when `GOOGLE_WEB_CLIENT_ID` is empty             |
| `POST /v1/auth/refresh`  | `{ refreshToken }`                                   | `200` new pair                                    | `401 INVALID_REFRESH_TOKEN`, `401 SESSION_EXPIRED`, `401 TOKEN_REUSED` (family revoked), `422`                                                   |
| `POST /v1/auth/logout`   | optional `{ refreshToken }` +/or bearer              | `204` (idempotent)                                | `401` when neither a valid bearer token nor a body token is present                                                                              |
| `GET /v1/me`             | — (bearer)                                           | `200 { id, email, displayName, role, createdAt }` | `401`, `403 ACCOUNT_DISABLED`                                                                                                                    |
| `PATCH /v1/me`           | `{ displayName }` (2–80; strict: unknown keys → 422) | `200` updated user                                | `401`, `422`                                                                                                                                     |

Session shape (`register`/`login`/`google`/`refresh`):

```json
{
  "accessToken": "eyJhbGciOi...",
  "refreshToken": "qKBfhP0vT7IcbDqkYlVJbWdOZzX6c3hF2nR5tU8vAwE",
  "expiresIn": 900,
  "user": { "id": "7c9e…", "email": "ana@example.com", "displayName": "Ana", "role": "citizen" }
}
```

### Refresh rotation and reuse detection

- Every refresh **rotates**: the old token is marked `revoked_at` and linked to
  its successor via `replaced_by`; the new token keeps the same `family_id`.
- **Replaying an already-used/revoked token revokes the entire family**
  (`UPDATE refresh_tokens SET revoked_at = now() WHERE family_id = … AND revoked_at IS NULL`)
  and answers `401 TOKEN_REUSED`. The client must drop the session and show Login.
- Expired token → `401 SESSION_EXPIRED`. Unknown token → `401 INVALID_REFRESH_TOKEN`.
- Plaintext refresh tokens are never stored; only their SHA-256 hash (`bytea`).

### Password policy and hashing

- Policy: 10–128 characters, at least one letter and one digit, and not in an
  embedded list of common passwords (`src/modules/auth/common-passwords.ts`, a
  curated ~300-entry MVP subset — no external service).
- Hashing: **Argon2id** (`m=19456, t=2, p=1`, PHC string format) via
  `@node-rs/argon2` (prebuilt binaries; no gyp).
- **Legacy support:** D1's seeded `scrypt$<salt>$<key>` format (N=16384, r=8,
  p=1, keylen 64) still verifies; after a successful login the hash is
  transparently upgraded to Argon2id.

### Rate limiting

In-memory sliding window, 10 attempts / 60 s per key:

- `login:<ip>:<email lowercase>` — only failed logins consume the window.
- `register:<ip>` and `google:<ip>` — every request counts.

Limited requests answer `429 RATE_LIMITED` with a `Retry-After` header
(seconds). **This state lives in the API process**: it resets on restart and
is not shared between replicas. Scale-out deployments must move it to Redis
(or another shared store) — swap the `RateLimiter` injected in `createApp`.

### Google sign-in

- The Android app uses Credential Manager with its **Android** OAuth client
  (package name + SHA-1 fingerprints registered in Google Cloud).
- The backend verifies the ID token with `jose` against Google's remote JWKS,
  enforcing issuer `accounts.google.com`/`https://accounts.google.com`,
  audience `GOOGLE_WEB_CLIENT_ID` (the **Web** client), expiry (60 s skew) and
  `email_verified=true`. No `google-auth-library` dependency.
- `google_sub` match → login. Email match with a local account →
  `409 ACCOUNT_LINK_REQUIRED` (Google is **never auto-linked**, preventing
  account takeover). Otherwise a citizen is created with `password_hash=null`.
- With `GOOGLE_WEB_CLIENT_ID` empty, `POST /v1/auth/google` answers `500`
  INTERNAL with the fixed detail "Google sign-in is not configured on the
  server".

### Roles

The `user_role` enum uses lowercase values: **`citizen`** = plan's
`CIUDADANO`, **`municipal`** = plan's `ENTIDAD`. Registration and Google
sign-in always assign `citizen`; `municipal` (and the schema-only `admin`) are
provisioned by seed/SQL. `GET /v1/admin/ping` is a temporary probe that
answers `{ "ok": true }` for `municipal` and `403` for `citizen`.

### curl walkthrough

```bash
# Register
curl -i -X POST http://localhost:3000/v1/auth/register \
  -H 'Content-Type: application/json' \
  -d '{"email":"ana@example.com","password":"unaClaveLarga1","displayName":"Ana","acceptedPrivacy":true}'

# Login (seeded user)
curl -s -X POST http://localhost:3000/v1/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"email":"test@ecosoft.local","password":"<your chosen test password>"}'

# Refresh (rotate) — use the refreshToken from the previous response
curl -s -X POST http://localhost:3000/v1/auth/refresh \
  -H 'Content-Type: application/json' \
  -d '{"refreshToken":"<refreshToken>"}'

# Profile
curl -s http://localhost:3000/v1/me -H "Authorization: Bearer <accessToken>"

# Update profile
curl -s -X PATCH http://localhost:3000/v1/me \
  -H "Authorization: Bearer <accessToken>" -H 'Content-Type: application/json' \
  -d '{"displayName":"Ana Gómez"}'

# Logout (bearer revokes all of the user's refresh tokens)
curl -i -X POST http://localhost:3000/v1/auth/logout \
  -H "Authorization: Bearer <accessToken>"
```

## Reporting backend (D3)

### Two-axis waste classification

The model keeps two orthogonal axes (ADR-10):

| Axis         | Question                     | Source                                      | Use                                                            |
| ------------ | ---------------------------- | ------------------------------------------- | -------------------------------------------------------------- |
| **Stream**   | Which bag/container?         | DL 1278 + NTP 900.058:2019                  | Shown to citizens, groups the catalog, feeds `stream=` filters |
| **Category** | What residue and how urgent? | Operational, reviewed with the municipality | Owns `type_weight`, the objective part of the priority score   |

`GET /v1/streams` returns `aprovechable` (verde), `no_aprovechable` (negro),
`organico` (marrón), `peligroso` (rojo) and `especial` (neutro — the NTP does
not define a fifth color). `GET /v1/categories` returns the 12 operational
categories with `typeWeight`, `examples`, `handlingNote` and the derived
`referencePriority` (≥80 alta, 55–79 media, <55 baja).

`type_weight` is an **operational, server-owned judgement** (health/environmental
risk, leachates and vectors, volume/obstruction, recyclability), not a norm
value. Clients never send it: `POST /v1/reports` ignores and logs any
client-provided `typeWeight` or `stream`.

### Report creation flow

1. `POST /v1/uploads` (citizen) validates `image/jpeg|png|webp` and size ≤8 MB
   and returns a 5-minute presigned PUT URL. The key is always
   `reports/{userId}/{uuid}.{ext}`.
2. The client PUTs the file directly to MinIO/S3.
3. `POST /v1/reports`:
   - checks idempotency by `(userId, clientUuid)` **before** touching the image;
   - verifies the key belongs to the caller (403) and exists (404);
   - checks size and **real magic bytes** (JPEG/PNG/WebP);
   - downloads, EXIF-orients, resizes to ≤1600 px on the long side, re-encodes
     JPEG 85 without metadata, replaces the original and writes a 480 px
     `*_thumb.jpg`;
   - inside one transaction: advisory-locks the ~11 m cell, joins or creates the
     active cluster within 75 m, inserts the report and the initial history row
     (`null → pendiente`), computes priority from SQL inputs, refreshes cluster
     counts and recomputes up to 100 active peers.
   - returns **201** (or **200** on an idempotent replay) with `category.stream`
     and the full `priority.breakdown`.

### Información pública y actividad ciudadana

- Las páginas `/como-funciona`, `/privacidad` y `/terminos` están disponibles sin iniciar sesión. La página de funcionamiento muestra los pesos y umbrales que utiliza la API desplegada.
- `GET /v1/rewards/summary` devuelve a la cuenta ciudadana su saldo, sus reportes enviados, los resueltos y los acreditados. Los borradores locales se consultan en Reportes guardados.
- La migración `025_lima_metropolitana_sensitive_zones.sql` incorpora límites distritales referenciales del [INEI publicados por el MINAM](https://geoservidorperu.minam.gob.pe/arcgis/rest/services/Servicios_Riesgos_DGCCD/Limite_Distrital/MapServer/0) y zonas sensibles de [OpenStreetMap, ODbL](https://www.openstreetmap.org/copyright), con datos del [extracto de Perú de Geofabrik](https://download.geofabrik.de/south-america/peru.html). Las zonas conservan el contorno cuando existe. Los lugares representados por puntos tienen una referencia circular de 20 m. La cobertura depende de la cartografía y puede ampliarse desde el mapa municipal.

### Prioridad sanitaria y ambiental (v4)

EcoSoft ayuda a la ciudadanía a comunicar acumulaciones y a la municipalidad a decidir dónde actuar primero para reducir la exposición a residuos en espacios públicos. El Decreto Legislativo 1278, artículo 30, respalda el criterio de peligrosidad del catálogo. La guía de la OMS sobre residuos sólidos y salud explica las vías de exposición y la mayor vulnerabilidad de los niños. Los pesos, distancias y umbrales de abajo son parámetros operativos del proyecto.

| Factor | Peso | Cálculo |
| --- | ---: | --- |
| Tipo de residuo | 60 % | Puntaje de 0 a 100 en el catálogo del servidor. |
| Cercanía a zona sensible | 20 % | Mayor aporte entre las zonas a menos de 300 m. Disminuye de forma lineal con la distancia al borde. |
| Recurrencia | 15 % | Cada reporte adicional de los últimos 30 días, a 50 m o menos, agrega 20 al factor hasta 100. Incluye casos resueltos. |
| Percepción ciudadana | 5 % | La valoración baja, media o alta aporta 0, 2.5 o 5 puntos al total. |

- Baja por debajo de 34, media desde 34 y alta desde 67. El catálogo peligroso tiene un mínimo de prioridad media.
- Un reporte aislado de papel vale 12 puntos con percepción baja y 17 con percepción alta. Un residuo peligroso dentro de un colegio vale 78 puntos aun con percepción baja.
- El puntaje es una herramienta operativa para ordenar la atención. La persona confirma la categoría sugerida y la municipalidad verifica la evidencia.
- Android ofrece una capa histórica separada de 90 días. Amarillo, naranja y rojo representan concentraciones crecientes, combinando proximidad entre reportes y su prioridad. Los filtros de marcadores y el estado resuelto no excluyen datos del historial. La capa muestra un aviso cuando el resultado del área llega al límite.
- El reporte puede tener un punto o un tramo recto desde un inicio hasta un fin de 5 m a 2 km. Para calles con curvas o acumulaciones separadas pueden usarse varios tramos. La distancia del tramo a una zona o a un reporte es la mínima entre sus geometrías.

Al confirmar una categoría peligrosa, la aplicación muestra una orientación para reportar sin manipular el residuo. En la cámara con flash, de 18:00 a 06:00 el modo inicial es encendido, según la hora del dispositivo. Durante el día es automático. La persona puede cambiarlo.

En el registro con correo, la fecha se usa para la verificación y no se guarda en el perfil. El aviso para menores de 14 años indica cómo reportar con ayuda de un adulto. El reglamento peruano exige el consentimiento de quien ejerce la patria potestad o tutela en los supuestos correspondientes. Consulta los artículos 22 y 25 del [Decreto Supremo 016-2024-JUS](https://cdn.www.gob.pe/uploads/document/file/7568330/6426760-decreto-supremo-n-016-2024-jus-reglamento-de-la-ley-n-29733-ley-de-proteccion-de-datos-personales-publicado-nov-2024.pdf#page=8).

Fuentes de referencia: [Decreto Legislativo 1278](https://busquedas.elperuano.pe/api/visor_html/1466666-4) y [OMS, residuos sólidos y salud](https://www.who.int/tools/compendium-on-health-and-environment/solid-waste).

### Clusters, zones and recomputation

El piloto municipal de San Marcos toma como referencia el Cercado de Lima. La bandeja permite activar el filtro **Entorno de San Marcos**, que consulta si el punto o tramo cae en la huella del campus o a hasta 300 m de ella. Se activa en la primera apertura de la bandeja y se puede desactivar para consultar otras zonas. El ámbito del piloto corresponde a la atención del Cercado de Lima por la [Municipalidad Metropolitana de Lima](https://www.gob.pe/institucion/munilima/organizacion).

La migración 016 activa nueve receptores en el entorno: la Ciudad Universitaria, cinco centros educativos, dos centros de salud y un tramo de referencia del río Rímac. El corredor hídrico usa un búfer de 12 m desde el eje cartografiado y es aproximado. Los contornos y ejes tienen atribución a [OpenStreetMap](https://www.openstreetmap.org/copyright). La [UNMSM](https://www.unmsm.edu.pe/comunidad/vida-universitaria) ubica su Ciudad Universitaria en el Cercado de Lima.

Para cargar huellas cartográficas, aplica primero la migración 014. El archivo [zonas-la-victoria.geojson](data/zonas-la-victoria.geojson) es una muestra de cuatro polígonos de La Victoria. Incluye escuelas y establecimientos de salud. Los datos provienen de [OpenStreetMap](https://www.openstreetmap.org/copyright) y se distribuyen bajo ODbL.

```powershell
npm run db:migrate
npm run db:import-zones -- data/zonas-la-victoria.geojson correo-municipal
npm run db:recompute
```

Puedes usar otro GeoJSON exportado de OpenStreetMap mediante [Overpass Turbo](https://wiki.openstreetmap.org/wiki/Overpass_turbo/GeoJSON). El importador admite escuelas, centros de salud y cuerpos de agua con geometría Polygon o MultiPolygon e identificador `way/…` o `relation/…`. Registra mapas con una cuenta municipal existente, evita duplicados por identificador y conserva los círculos manuales de la base. La muestra es parcial y sus contornos corresponden a la cartografía disponible.

Si el entorno tiene variables `PRIORITY_W_*` configuradas, valida sus valores y la versión antes de recalcular. Actualiza la API y aplica las migraciones antes de distribuir Android.

### Corrección de categoría

El ciudadano puede corregir el tipo de un reporte propio mientras se encuentre pendiente. La solicitud `PATCH /v1/reports/{id}/category` lleva el ID actual y el nuevo. Se bloquea el reporte durante la transacción para coordinar la corrección con el inicio de atención. El servicio vuelve a calcular la prioridad con el catálogo y registra los nombres y puntajes anteriores y nuevos en el historial que consulta la municipalidad. Un reintento de la misma corrección no duplica el historial.

### Direcciones, zonas sensibles y reciclaje

El formulario de Android guía al usuario por Residuo, Ubicación y Revisar. En Ubicación se distingue entre un solo punto y un tramo de calle. Un tramo exige confirmar por separado A (inicio) y B (fin). La ubicación del teléfono puede usarse explícitamente para cualquiera de los dos extremos. Mientras se marca B, el mapa muestra A como referencia. Un borrador puede conservar el tramo incompleto hasta que el ciudadano lo termine.

La dirección se consulta con el geocodificador de Android. Si este no responde, la app puede mostrar una referencia aproximada de calles cerca de San Marcos a partir de datos locales de OpenStreetMap. La miniatura muestra el pin seleccionado o una franja que estima el alcance entre ambos extremos.

La migración `018_lima_oeste_zones.sql` amplía la cobertura al entorno de Lima oeste y al área colindante del Callao. Incluye principalmente centros educativos y de salud identificados en OpenStreetMap. Donde el mapa trae solo un punto se usa un radio referencial de 20 m. Se aplica el mismo cálculo de exposición que en el piloto. La base espacial y las consultas se ejecutan en la API, y Android dibuja las zonas visibles en el mapa. [Datos de OpenStreetMap y licencia ODbL](https://www.openstreetmap.org/copyright).

La migración `019_published_recycling_points.sql` incorpora estaciones publicadas por sus operadores o la Municipalidad Metropolitana de Lima. `GET /v1/recycling-points/published` muestra puntos activos con fuente pública en el rectángulo consultado y permite buscar desde un borrador sin iniciar sesión. Android recomienda estaciones compatibles a hasta 3 km y distingue sus marcadores de los reportes. Los pines corresponden a los locales de referencia. [Programa Recicla Consciente](https://reciclaconsciente.pe/unete/) · [Anexo municipal de estaciones](https://sinia.minam.gob.pe/sites/default/files/archivos/public/docs/ilovepdf_merged%20%2864%29.pdf#page=172) · [Guía del MINAM](https://perulimpio.minam.gob.pe/yo-reciclo/).


- A report joins the nearest **active** cluster within 75 m whose
  `last_seen_at` is within 30 days; otherwise a cluster is created. Centroid is
  `ST_Centroid(ST_Collect(geom::geometry))::geography`; `report_count` and
  `active_count` are recomputed from `reports` (never drift). Advisory lock:
  `pg_advisory_xact_lock(hashtext(round(lat,4)||','||round(lng,4)))`.
- Zone weights are server-derived: `cuerpo_agua=1.00`, `colegio=0.90`,
  `centro_salud=0.80`, `otro=0.60`; radius 20–500 m.
- Zone create/update/delete enqueues `zone_recompute`; the worker (started only
  by `server.ts`, every 2 s) recomputes active reports within the configured influence of the zone
  edge. That is what makes “priority rises ≤30 s after zone creation” true.
- Status changes (`pendiente→en_atencion`, `en_atencion→resuelto`,
  `en_atencion→pendiente` with note, `resuelto→en_atencion` with note) validate
  `expectedStatus`, write history and recompute the report plus its cluster
  peers **synchronously** (accepted deviation for consistency; the plan called
  peer recomputation eventual).
- `priority_jobs` uses `FOR UPDATE SKIP LOCKED`, 3 attempts, `affected_count`
  and error text. Integration tests drain it deterministically with
  `runPriorityJobsTick()`.

### Recycling points

Physical collection points are municipal-managed and readable by any
authenticated user. Each point stores a `geography(Point,4326)` location, a type
(`contenedor`, `centro_acopio`, `punto_movil`), optional `address` and `schedule`,
and `acceptedStreams` (waste-stream codes) plus `acceptedCategoryIds` (catalog
category IDs). At least one material is required; category IDs are validated
against active catalog rows in the same transaction. Reads support `bbox`,
`near`, `stream` and `categoryId`; writes are restricted to `municipal` (and
`admin`) and use logical deletion (`isActive=false`).

Unlike sensitive zones, recycling points are informational: they never feed the
priority formula, enqueue `priority_jobs` or require `db:recompute`. The module
is `src/modules/recycling-points/` and its table is created by migration 013.

### Media access

`GET /v1/media/{key}` requires a JWT. Only keys under `reports/` are accepted;
traversal, double-encoding and absolute URLs are rejected. Images are civic
evidence visible to any authenticated user, but the reporter identity is never
exposed. Notes and detailed history are returned only to the owner or a
municipal user. Responses carry the object `ETag` and
`Cache-Control: private, max-age=86400`.

### Runbooks

```bash
# Recompute every active report (nightly, batches of 500)
npm run db:recompute

# After changing one category's type_weight
npm run db:recompute -- --category=vidrio --batch=500

# After changing PRIORITY_* weights: bump PRIORITY_CONFIG_VERSION, redeploy,
# then run the full recompute above. Old breakdowns remain auditable.

# Delete orphan uploads older than 24 h (e.g. hourly)
npm run storage:cleanup -- --dry-run
npm run storage:cleanup
```

`storage:cleanup` only lists/deletes under `reports/` and only when no
`reports.image_key`/`thumb_key` references the object. It never deletes with a
prefix outside `reports/`.

## Migrations

- Location: `backend/migrations/NNN_description.sql`, applied in filename order.
- Runner: `src/db/migrate.ts` (no ORM, plain SQL). Each file runs in its own
  transaction and is recorded in `schema_migrations` (`version`, `checksum`,
  `applied_at`) with a SHA-256 checksum and a PostgreSQL advisory lock.
- **Migrations are immutable.** Editing an applied file makes the runner fail
  with a checksum mismatch. Add a new numbered migration instead.
- `db:create` connects to the maintenance `postgres` database derived from
  `DATABASE_URL` and quotes the target identifier safely.
- `001_extensions.sql` installs `postgis`, `pgcrypto` and `citext`.
- `002_initial_schema.sql` is intentionally minimal: `users`, `waste_streams`,
  the original `categories`, `user_role` and the shared `set_updated_at()`
  trigger.
- `003_refresh_tokens.sql` (D2) adds `users.is_active` and the
  `refresh_tokens` table (SHA-256 `token_hash` bytea, `family_id`,
  `replaced_by`) with unique `(token_hash)` and lookup indexes.
- `004_reporting_schema.sql` (D3) extends `waste_streams` (color label,
  description, examples), **replaces** `categories` with the smallint-identity
  shape and seeds the 5 streams / 12 categories with `OVERRIDING SYSTEM VALUE`,
  then creates `report_clusters`, `reports` (geography Point, checks, unique
  `(user_id, client_uuid)`, GiST and B-tree indexes, `updated_at` trigger) and
  `report_status_history`. SQL comments cite DL 1278 / NTP 900.058:2019 and the
  operational nature of `type_weight`.
- `005_zones_priority_jobs.sql` (D3) creates `sensitive_zones` (GiST, weight
  check 0–1, radius 20–500) and `priority_jobs`. Documented deviations:
  `type` also accepts `cluster_recompute`, `cluster_id` supports that job and
  `attempts` enforces the 3-attempt budget.
- `006_account_deletion.sql` adds `users.deleted_at` (account deletion
  anonymizes the user row; reports are kept without an identifiable owner).
- `007_notifications.sql` (D8) creates `device_tokens`, `notifications` and the
  FCM `notification_outbox`.
- `008_rewards.sql` creates `reward_verifications`, `reward_products` and
  `reward_redemptions` (unique `(user_id, request_id)` idempotency key).
- `009_account_recovery.sql` creates `password_recovery` (one active code per
  user, stored as a hash, 20-minute expiry enforced by the route).
- `010_reward_product_images.sql` adds `reward_products.image_url`
  (nullable, `https://`-only CHECK).
- `011_clarify_electronics_guidance.sql` rewrites the `electronicos` category
  `handling_note` (data-only UPDATE, no schema change).
- `012_report_media.sql` creates `report_media`, the table backing the
  optional `STORAGE_BACKEND=postgres` image storage (inert under the default
  `s3` backend).

### Seed data

`npm run db:seed` is idempotent:

- 5 normative streams: `aprovechable`, `no_aprovechable`, `organico`,
  `peligroso`, `especial` with color tokens `stream-green`, `stream-black`,
  `stream-brown`, `stream-red`, `stream-special` and their descriptions,
  examples and Spanish color labels.
- 12 operational categories upserted by `slug` (the seed is the source of
  truth): `peligrosos` 100, `electronicos` 90, `escombros` 85, `voluminosos`
  70, `sanitarios` 65, `organicos` 60, `mixtos` 55, `plasticos` 40, `vidrio`
  35, `metales` 30, `textiles_madera` 25, `papel` 20 — with descriptions,
  examples, Material Symbol icon and handling notes.
- Two demo users. Configure passwords before seeding to sign in. Unset values generate random passwords for new users.
  - `test@ecosoft.local` → role `citizen`
  - `entidad@ecosoft.local` → role `municipal`
- Demo data (only when the marker zone “Colegio San José (demo)” is absent):
  3 sensitive zones around `SEED_CENTER_LAT/LNG` (school, water body, health
  centre) and 12 reports with varied categories, severities, statuses and
  dates within the last 30 days. Placeholder JPEGs are generated with sharp
  (EXIF-free) and uploaded to the bucket, then go through the real creation
  pipeline (sanitize, cluster, priority, history).

Passwords are hashed with **Argon2id** (`m=19456, t=2, p=1`). Catalog rows are
upserted; existing users are never overwritten (their passwords are preserved)
and the seed re-activates the seed users if they were deactivated. The demo
seed is skipped on the second run, so `db:seed` is idempotent.

### Reset

```bash
npm run db:reset
```

**Destructive.** It terminates connections, drops and recreates the database
from `DATABASE_URL`, then migrates and seeds. It refuses to run with
`NODE_ENV=production` unless `-- --force` is passed. Use it only for local/CI
databases.

## Object storage

`npm run storage:init` performs an S3 `CreateBucket` for `S3_BUCKET`, treating
`BucketAlreadyOwnedByYou` / `BucketAlreadyExists` as success. The S3 client uses
path-style addressing (required by MinIO). Compose also runs a one-shot
`minio-init` service, so a normal `docker compose up -d` already creates the
bucket; the npm script is there for non-Compose environments and verification.

Uploads are presigned with `@aws-sdk/s3-request-presigner` (5-minute TTL) and
sanitized with **sharp** (prebuilt native binaries; no gyp). `storage:cleanup`
removes orphan objects under `reports/` older than 24 h that have no report row.

## Tests

`npm test` runs hermetic Vitest + Supertest suites: config validation, health and
readiness with injected probes, RFC 9457 errors, request ids, body limits, CORS,
OpenAPI, the D2 auth suites (password hashing/policy, JWT sign/verify, Google
verifier with a local JWKS, the full `/v1/auth/*` surface) and the D3 suites:

- `priority.service.test.ts`: severity, distances, zone weights, frequency,
  exact thresholds (39.99/40/69.99/70), the 81.0 golden example, the hazard
  floor, the 12-category golden table, config validation and breakdown keys.
- `reports.http.test.ts`: role guards, 422 validation, idempotent 200 replay,
  unknown/inactive categories, ignored client `typeWeight`, summary privacy,
  notes visibility, stale expectedStatus/invalid transitions, uploads and the
  media proxy (traversal, ETag, cache headers).
- `zones.http.test.ts`: server-derived weights, bounds, bbox/near filters and
  queued recomputation.

No database or MinIO is needed for these: services/repositories are fakes
injected through `createApp({ reports: … })`.

Optional destructive integration suite (real PostGIS + MinIO; it resets the
configured database several times). It loads `backend/.env` for the storage
credentials, so make sure the bucket exists or let the seed create it:

```bash
RUN_DB_TESTS=1 DATABASE_URL=postgresql://ecosoft:ecosoft@localhost:5433/ecosoft npm test
```

It covers migrations 001→012 from scratch, seed idempotency, real image
sanitization (EXIF stripped, resized, thumbnail), idempotent `clientUuid`
replays, missing/foreign/fake/oversized images, 40 m vs. 100 m clustering,
frequency changes after resolving, zone recomputation through
`runPriorityJobsTick()` (100 m raises, 600 m does not, delete lowers), bbox
limits, `sort=priority`, `stream=` filters, stale `expectedStatus` (409),
invalid transitions (422) and category `type_weight` recomputation.

Coverage thresholds live in `vitest.config.ts` (global ≥60% for lines,
statements, functions and branches).

## CI

`.github/workflows/backend.yml` runs on changes to `backend/**`,
`docker-compose.yml` or itself:

1. Node 22 with npm cache; `npm ci`.
2. `typecheck`, `lint`, `format:check`, `test`, `build`.
3. PostgreSQL/PostGIS and MinIO service containers (dummy credentials, health
   checks).
4. `db:create`, `db:migrate`, `db:seed`, `storage:init`, then `test` again.

No secrets are required; all values are CI-only dummies.

## Troubleshooting

| Symptom                                             | Fix                                                                                                                                                                                                                |
| --------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| `EADDRINUSE` on `3000`                              | `lsof -i :3000` / `ss -ltnp`; stop the other process or set `PORT`.                                                                                                                                                |
| PostgreSQL port 5432 already used by a host install | The container is mapped with `POSTGRES_PORT` (default `5432`). Run `POSTGRES_PORT=5433 docker compose up -d` and set `DATABASE_URL=postgresql://ecosoft:ecosoft@localhost:5433/ecosoft`. Keep both values aligned. |
| `Migration ... changed after it was applied`        | Never edit applied files. Add a new migration. Locally, `npm run db:reset` (destructive).                                                                                                                          |
| `password authentication failed for user "ecosoft"` | Another PostgreSQL is answering on that port. Confirm with `POSTGRES_PORT=5433` and the matching `DATABASE_URL`.                                                                                                   |
| MinIO refuses to start with `file access denied`    | The Alpine MinIO build runs as `minio` but a fresh named volume is root-owned; compose deliberately sets `user: '0:0'` for local dev. Remove `ecosoft_minio` and recreate if the volume is corrupt.                |
| MinIO bucket missing                                | `npm run storage:init`, or `docker compose up -d minio-init`.                                                                                                                                                      |
| `Invalid environment configuration`                 | Read the listed variables, compare with `.env.example`; copy the example again if needed.                                                                                                                          |
| `/docs` blank page                                  | Check the browser console and CSP; Scalar assets are served from `/docs/assets/scalar.js` (no internet needed).                                                                                                    |

## D4+ extension points

- Add feature modules under `src/modules/<feature>/` with a `*.routes.ts` Router
  and Zod schemas. Mount the router in `src/app.ts` (or pass `extraRoutes` in
  tests).
- Register new schemas and paths in `src/modules/openapi/registry.ts` (auth does
  it in `src/modules/auth/auth.schemas.ts` and D3 in
  `src/modules/reports/reports.schemas.ts`); they are automatically served at
  `/openapi.json` and rendered in `/docs`.
- Business endpoints use the `/v1` prefix and camelCase JSON.
- Use `AppError` with a stable code for expected client errors; unknown errors
  become opaque `INTERNAL` problems.
- Business tables are owned by their deliverable migration (D2 auth, D3 reports
  and PostGIS). Add new numbered migrations; never edit applied ones.
- New endpoints can authenticate requests with `createRequireAuth` /
  `requireRole` from `src/modules/auth/middleware.ts`; the emitted access
  tokens (`aud=ecosoft-android`) are the contract. D3 modules are injected into
  `createApp({ reports: … })`; the priority worker belongs to `server.ts`.

### Cobertura distrital y gestión territorial

Las migraciones 020 a 023 agregan un directorio de 13 distritos de Lima y Callao con límites censales referenciales, siete tipos de residuo y zonas sensibles de OpenStreetMap. Los datos no representan un convenio con las municipalidades. La cobertura cartográfica es parcial y se conserva la atribución a las fuentes. Las zonas importadas conservan su identificador OSM.

Dentro de **Perfil → Gestión territorial**, el personal puede abrir el mapa de zonas sensibles y añadir o editar lugares de reciclaje con ubicación y categorías admitidas. El servidor restringe la bandeja priorizada, los cambios de estado y la gestión de zonas y estaciones a la jurisdicción de las cuentas asignadas. Los reportes de tramo se consideran dentro de un distrito cuando su geometría intersecta su límite cartográfico. Los registros de instalaciones se comprueban por su ubicación. Las cuentas municipales previas mantienen su acceso hasta que se les asigna un distrito.

Solo un operador con acceso de administración de la base puede provisionar otra cuenta con el comando de abajo. La contraseña se lee de la variable de entorno `ECOSOFT_NEW_MUNICIPAL_PASSWORD` y se guarda como hash. Una cuenta ciudadana anterior no se transforma al usar este comando.

```powershell
npm run db:add-municipal -- 150121 correo@dominio.institucional "Nombre de la cuenta"
```

Aplica primero `npm run db:migrate`. La aplicación utiliza el catálogo de la API al conectarse y contiene una copia de las 19 opciones para preparar borradores sin conexión. Los identificadores de las 12 categorías anteriores se mantuvieron.

[Cartografía distrital de referencia](https://geoservidorperu.minam.gob.pe/arcgis/rest/services/Servicios_Riesgos_DGCCD/Limite_Distrital/MapServer/0) · [Datos de OpenStreetMap y licencia ODbL](https://www.openstreetmap.org/copyright).

### Avisos de residuos peligrosos

El alta de un residuo peligroso o la corrección de un reporte pendiente a ese tipo genera un aviso en la bandeja municipal. Las cuentas asignadas reciben el aviso si la geometría del reporte intersecta su distrito. Las cuentas autorizadas de alcance general conservan su cobertura. La bandeja guarda una sola alerta por destinatario y reporte, y las notificaciones de cambio de estado del ciudadano se conservan por separado.

La aplicación abre la ficha según el rol de la sesión. La bandeja integrada funciona con la API y la base de datos. El envío de avisos del sistema requiere una configuración activa de Firebase Cloud Messaging.
