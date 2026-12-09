# EcoSoft

Aplicación móvil de reporte y priorización de puntos de acumulación de residuos
sólidos. Monorepo del cliente Android nativo, la API REST y la infraestructura
local.

## Arquitectura

```text
android/  Kotlin + Jetpack Compose · MVVM por paquetes (ui → domain → data)
backend/  Node.js 22 + Express 5 + TypeScript · routes → services → repositories
infra     docker-compose.yml en la raíz · PostgreSQL 16 + PostGIS 3.4 · MinIO (S3)
```

## Estructura del repositorio

```text
.
├── android/
│   ├── app/src/main/java/com/ecosoft/app/
│   │   ├── core/designsystem/{theme,component,icon}
│   │   ├── core/navigation/
│   │   ├── domain/model/
│   │   └── ui/{auth,home,map,profile,municipal,reports,common}
│   ├── app/src/debug/…/ui/debug/      # galería, ausente en release
│   ├── app/src/test/                  # tests JVM (tokens, contraste, fechas)
│   ├── gradle/libs.versions.toml
│   └── README.md
├── backend/
│   ├── src/{config,db,lib,modules}
│   ├── migrations/                    # SQL inmutable y versionado
│   ├── test/
│   ├── .env.example
│   └── README.md
├── plan/                              # plan, ADRs y verificación
├── .github/workflows/{android,backend}.yml
├── docker-compose.yml
└── README.md
```

## Requisitos

| Herramienta | Versión | Notas |
|---|---|---|
| JDK | **21** | El wrapper de Gradle aprovisiona uno compatible si falta. |
| Android Studio | última estable | SDK **37** (`android-37.0`), Build Tools 37.0.0 |
| Node.js | 22 LTS | Backend y CI |
| Docker Engine + Compose | v2+ | PostgreSQL/PostGIS y MinIO |
| Dispositivo o emulador | API 26+ | Mínimo soportado (`minSdk 26`) |

No se necesita instalar PostgreSQL ni MinIO: los contenedores del compose los
proveen.

## Arranque rápido

### 1. Infraestructura local

```bash
docker compose up -d
docker compose ps                 # espera "healthy" en db y minio
```

Por defecto PostgreSQL se publica en `5432`. **Si ese puerto ya está ocupado**
por un PostgreSQL del host (caso del entorno de desarrollo de referencia), usa
`5433`:

```bash
POSTGRES_PORT=5433 docker compose up -d
```

En este repositorio el archivo local `.env` (ignorado por git) fija
`POSTGRES_PORT=5433`, así que `docker compose up -d` ya usa ese puerto.

### 2. Backend

```bash
cd backend
cp .env.example .env              # nunca se versiona
# Si usas POSTGRES_PORT=5433, ajusta DATABASE_URL al mismo puerto.
npm ci
npm run db:create
npm run db:migrate
npm run db:seed
npm run storage:init              # idempotente
npm run dev                       # http://localhost:3000
```

Verificación rápida:

```bash
curl http://localhost:3000/healthz
curl http://localhost:3000/readyz
curl http://localhost:3000/openapi.json | head
# Abre http://localhost:3000/docs
```

Cuentas locales de prueba

| Usuario | Variable en backend/.env | Rol |
|---|---|---|
| `test@ecosoft.local` | `DEMO_CITIZEN_PASSWORD` | citizen |
| `entidad@ecosoft.local` | `DEMO_MUNICIPAL_PASSWORD` | municipal |

`npm run db:seed` genera una contraseña aleatoria para cada cuenta nueva si su variable está vacía. Para usar las cuentas de muestra, configura sus contraseñas antes de sembrar o actualízalas con `npm run db:set-password -- <email> <nueva>`.

Prueba rápida del API de autenticación:

```bash
curl -s -X POST http://localhost:3000/v1/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"email":"test@ecosoft.local","password":"<contraseña de prueba elegida>"}' | head
# El contrato completo vive en http://localhost:3000/docs
```

Para habilitar «Continuar con Google», configura el cliente OAuth web como
`GOOGLE_WEB_CLIENT_ID` en la API. Android consulta `GET /v1/auth/providers`
al usar el botón. `android/local.properties` permite fijar el mismo ID web
de forma opcional para compilaciones locales. Registra también un cliente
OAuth de tipo Android con el paquete `com.ecosoft.app` y la huella SHA-1 del
APK en el mismo proyecto de Google Cloud.

En el entorno del equipo, aplica `npm run db:migrate` antes de actualizar
la API y consulta `/readyz` al desplegar. Los despliegues con fotos en S3
deben conservar su configuración de almacenamiento. Para instalaciones
nuevas, `STORAGE_BACKEND=postgres` permite guardar las fotos en PostgreSQL.
Configura `MUNICIPAL_PROVISIONING` como variable privada del servidor con el
correo, el nombre y el hash Argon2id de la cuenta municipal.

### 3. Android

```bash
cd android
cp local.properties.example local.properties
# Edita sdk.dir y, si aplica, BASE_URL_DEBUG.
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

El ejemplo incluye `BASE_URL_DEBUG`, `BASE_URL`, Google Sign-In, cámara del mapa
y las claves de firma release (opcionales). En el emulador,
`BASE_URL_DEBUG=http://10.0.2.2:3000/v1` alcanza el backend del host; en un
dispositivo físico usa la IP LAN del equipo y el puerto 3000.

La app abre en **Login** (splash → sesión). Regístrate o entra con los usuarios
sembrados; el rol ciudadano ve Inicio/Mapa/Perfil y la entidad municipal ve
Bandeja/Mapa/Perfil. **Perfil → Galería de componentes** (solo debug) abre el
contrato visual. Detalles en [`android/README.md`](android/README.md).

## API y convenciones

| Endpoint | Propósito |
|---|---|
| `GET /healthz` | Liveness del proceso |
| `GET /readyz` | Readiness: PostgreSQL + storage, con latencias |
| `GET /openapi.json` | Contrato OpenAPI 3.1 generado desde Zod |
| `GET /docs` | Scalar API Reference servido localmente (sin CDN) |

- JSON `camelCase`, fechas ISO-8601 UTC, UUID, coordenadas WGS84 con 6 decimales.
- Errores `application/problem+json`:
  `{ type, title, status, detail, code, traceId, errors? }` con códigos estables.
- `X-Request-Id` en toda respuesta; se respeta uno válido enviado por el cliente.
- CORS restringido por allowlist; los clientes nativos no envían `Origin`.
- Límite de body JSON: 1 MB. Sin stack traces en respuestas.

## Design system

- **Light-first**, dynamic color desactivado. El modo oscuro se activa con el sistema.
- Tokens en `android/.../core/designsystem/theme/`:
  `Color.kt`, `Type.kt`, `Shape.kt`, `Spacing.kt`, `Motion.kt`, `Theme.kt`.
- Extensiones semánticas: `success`, prioridades y los cinco colores de corriente
  normativa (`stream-green/-black/-brown/-red/-special`), con contraste AA
  verificado por test (`EcoContrastTest`).
- Movimiento reducido: si `ANIMATOR_DURATION_SCALE == 0`, las duraciones son 0 y
  los skeletons se sustituyen por un spinner.
- Galería de componentes (`Perfil → Galería de componentes`) **solo en debug**;
  permite alternar dark/light, 100/150/200 % de fuente y movimiento reducido.

## Pruebas y CI

```bash
# Android
cd android
./gradlew assembleDebug testDebugUnitTest lintDebug

# Backend
cd backend
npm run typecheck && npm run lint && npm run format:check && npm run test && npm run build
```

CI:

- `.github/workflows/android.yml`: JDK 21, cache Gradle, `assembleDebug`,
  `testDebugUnitTest`, `lintDebug`.
- `.github/workflows/backend.yml`: Node 22, `npm ci`, typecheck, lint, format,
  tests, build y migraciones/seed contra PostGIS + MinIO.
