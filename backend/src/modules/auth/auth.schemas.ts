import { z } from 'zod';
import { problem500, problemContent, registry } from '../openapi/registry.js';

/**
 * OpenAPI schemas and paths for the D2 authentication module.
 *
 * The same Zod schemas validate request bodies in `auth.routes.ts`, so the
 * document can never drift from what the API actually accepts. The module
 * registers into the shared registry on import (ESM evaluates it once); both
 * `document.ts` and `auth.routes.ts` import it.
 */

export const UserRoleSchema = z.enum(['citizen', 'municipal', 'admin']);

export const UserSchema = registry.register(
  'User',
  z
    .object({
      id: z.uuid().openapi({ example: '7c9e6679-7425-40de-944b-e07fc1f90ae7' }),
      email: z.email().openapi({ example: 'ana@example.com' }),
      displayName: z.string().min(2).max(80).openapi({ example: 'Ana' }),
      // Plan roles CIUDADANO/ENTIDAD map to the lowercase schema values.
      role: UserRoleSchema.openapi({ example: 'citizen' }),
    })
    .openapi({
      description:
        'Public user. `role` uses the lowercase schema values: `citizen` (CIUDADANO) and `municipal` (ENTIDAD).',
    }),
);

export const MeResponseSchema = registry.register(
  'MeResponse',
  UserSchema.extend({
    createdAt: z
      .string()
      .datetime({ offset: true })
      .openapi({ example: '2026-11-29T12:00:00.000Z' }),
  }).openapi({ description: 'Authenticated profile returned by GET/PATCH /v1/me.' }),
);

export const AuthSessionResponseSchema = registry.register(
  'AuthSessionResponse',
  z
    .object({
      accessToken: z.string().openapi({
        description: 'HS256 JWT, 15 minutes, `iss=ecosoft`, `aud=ecosoft-android`.',
        example:
          'eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJzdWIiOiI3YzllNjY3OS03NDI1LTQwZGUtOTQ0Yi1lMDdmYzFmOTBhZTciLCJyb2xlIjoiY2l0aXplbiJ9.dQw4w9WgXcQ',
      }),
      refreshToken: z.string().openapi({
        description:
          'Opaque 32-byte token (base64url). Store it securely; it rotates on every use.',
        example: 'qKBfhP0vT7IcbDqkYlVJbWdOZzX6c3hF2nR5tU8vAwE',
      }),
      expiresIn: z
        .number()
        .int()
        .openapi({ description: 'Access token TTL in seconds.', example: 900 }),
      user: UserSchema,
    })
    .openapi({
      description:
        'Session issued by register/login/google/refresh. The refresh token rotates on every use; replaying an old one revokes the whole family (401 TOKEN_REUSED).',
    }),
);

export const RegisterRequestSchema = registry.register(
  'RegisterRequest',
  z
    .strictObject({
      email: z.email().openapi({ example: 'ana@example.com' }),
      password: z.string().min(1).openapi({
        description:
          '8-128 characters, at least one letter and one digit; common passwords are rejected.',
        example: 'unaClaveLarga1',
      }),
      displayName: z.string().min(2).max(80).openapi({ example: 'Ana' }),
      firstName: z
        .string()
        .trim()
        .min(1)
        .max(80)
        .regex(/^\p{L}[\p{L}\p{M}]*(?:[ '’-]\p{L}[\p{L}\p{M}]*)*$/u),
      lastName: z
        .string()
        .trim()
        .min(1)
        .max(80)
        .regex(/^\p{L}[\p{L}\p{M}]*(?:[ '’-]\p{L}[\p{L}\p{M}]*)*$/u),
      birthDate: z.iso.date(),
      acceptedTerms: z.boolean(),
      acceptedPrivacy: z.boolean().openapi({ description: 'Must be true to create an account.' }),
    })
    .openapi({
      description: 'Local registration. The role is always `citizen`. Unknown fields are rejected.',
    }),
);

export const LoginRequestSchema = registry.register(
  'LoginRequest',
  z.strictObject({
    email: z.email().openapi({ example: 'ana@example.com' }),
    password: z.string().min(1).openapi({ example: 'unaClaveLarga1' }),
  }),
);

export const GoogleAuthRequestSchema = registry.register(
  'GoogleAuthRequest',
  z
    .strictObject({
      idToken: z.string().min(1).openapi({
        description:
          'Google ID token obtained with Credential Manager (serverClientId = the Web client ID).',
        example:
          'eyJhbGciOiJSUzI1NiIsImtpZCI6IjEifQ.eyJpc3MiOiJodHRwczovL2FjY291bnRzLmdvb2dsZS5jb20ifQ.sig',
      }),
    })
    .openapi({
      description:
        'Login/registration with Google. Existing google_sub: 200. New user: 201. Local account with the same email: 409 ACCOUNT_LINK_REQUIRED (never auto-linked).',
    }),
);

export const RefreshRequestSchema = registry.register(
  'RefreshRequest',
  z.strictObject({
    refreshToken: z
      .string()
      .min(1)
      .openapi({ example: 'qKBfhP0vT7IcbDqkYlVJbWdOZzX6c3hF2nR5tU8vAwE' }),
  }),
);

export const LogoutRequestSchema = registry.register(
  'LogoutRequest',
  z
    .strictObject({
      refreshToken: z.string().min(1).optional().openapi({
        description:
          'Optional. When present, its rotation family is revoked. Without it, a valid bearer token revokes every refresh token of the user.',
      }),
    })
    .openapi({ description: 'Logout is idempotent and answers 204 with no body.' }),
);

export const MeUpdateRequestSchema = registry.register(
  'MeUpdateRequest',
  z
    .strictObject({
      displayName: z.string().min(2).max(80).openapi({ example: 'Ana Gómez' }),
    })
    .openapi({
      description:
        'The only editable profile field in D2. Unknown fields are rejected with 422 VALIDATION_ERROR.',
    }),
);

// ---------------------------------------------------------------------------
// Paths
// ---------------------------------------------------------------------------

const jsonBody = (schema: z.ZodType) => ({
  required: true,
  content: { 'application/json': { schema } },
});

const sessionResponse = {
  description: 'Session issued (fresh access + refresh tokens).',
  content: { 'application/json': { schema: AuthSessionResponseSchema } },
} as const;

const problem = (description: string) => ({
  description,
  content: problemContent,
});

const rateLimited429 = {
  description:
    'Rate limit exceeded: 10 attempts per 60 seconds per key. The response carries a `Retry-After` header in seconds.',
  content: problemContent,
} as const;

registry.registerPath({
  method: 'post',
  path: '/v1/auth/register',
  tags: ['auth'],
  summary: 'Register with email and password',
  description:
    'Creates a citizen account. Requires the privacy consent flag. Answers 201 with a full session.',
  request: { body: jsonBody(RegisterRequestSchema) },
  responses: {
    201: sessionResponse,
    409: problem('An account with this email already exists (`EMAIL_TAKEN`).'),
    422: problem(
      'Validation error: invalid email, weak password or `acceptedPrivacy` false (`VALIDATION_ERROR`).',
    ),
    429: rateLimited429,
    500: problem500,
  },
});

registry.registerPath({
  method: 'post',
  path: '/v1/auth/login',
  tags: ['auth'],
  summary: 'Log in with email and password',
  description:
    'Unknown email, wrong password and Google-only accounts all answer the same generic 401 INVALID_CREDENTIALS problem (no account enumeration). Legacy D1 scrypt hashes are upgraded to Argon2id after a successful login.',
  request: { body: jsonBody(LoginRequestSchema) },
  responses: {
    200: sessionResponse,
    401: problem('Generic invalid credentials (`INVALID_CREDENTIALS`).'),
    403: problem('The account is deactivated (`ACCOUNT_DISABLED`).'),
    422: problem('Validation error (`VALIDATION_ERROR`).'),
    429: rateLimited429,
    500: problem500,
  },
});

registry.registerPath({
  method: 'post',
  path: '/v1/auth/google',
  tags: ['auth'],
  summary: 'Log in or register with a Google ID token',
  description:
    'Verifies the ID token (signature, iss, aud = GOOGLE_WEB_CLIENT_ID, exp, email_verified). Answers 200 for an existing Google account, 201 for a newly created citizen, and 409 ACCOUNT_LINK_REQUIRED when the email belongs to a local account (Google is never auto-linked).',
  request: { body: jsonBody(GoogleAuthRequestSchema) },
  responses: {
    200: sessionResponse,
    201: sessionResponse,
    401: problem(
      'Invalid or expired token (`INVALID_GOOGLE_TOKEN`) or unverified Google email (`EMAIL_NOT_VERIFIED`).',
    ),
    409: problem('A local account with this email exists (`ACCOUNT_LINK_REQUIRED`).'),
    422: problem('Validation error (`VALIDATION_ERROR`).'),
    429: rateLimited429,
    500: problem500,
  },
});

registry.registerPath({
  method: 'post',
  path: '/v1/auth/refresh',
  tags: ['auth'],
  summary: 'Rotate the refresh token',
  description:
    'Exchanges a valid refresh token for a new pair. The previous token becomes invalid (replaced_by). Replaying a used token revokes the whole family and answers 401 TOKEN_REUSED; an expired token answers 401 SESSION_EXPIRED; an unknown one 401 INVALID_REFRESH_TOKEN.',
  request: { body: jsonBody(RefreshRequestSchema) },
  responses: {
    200: sessionResponse,
    401: problem('`INVALID_REFRESH_TOKEN`, `SESSION_EXPIRED` or `TOKEN_REUSED` (family revoked).'),
    422: problem('Validation error (`VALIDATION_ERROR`).'),
    500: problem500,
  },
});

registry.registerPath({
  method: 'post',
  path: '/v1/auth/logout',
  tags: ['auth'],
  summary: 'Log out',
  description:
    'Revokes the refresh-token family from the body, or every refresh token of the bearer-authenticated user when no body token is present. Idempotent: always 204 when a bearer token or a refresh token is provided.',
  request: { body: jsonBody(LogoutRequestSchema) },
  responses: {
    204: { description: 'Logged out (or nothing to revoke).' },
    401: problem('Neither a valid bearer token nor a refresh token was provided.'),
    500: problem500,
  },
});

registry.registerPath({
  method: 'get',
  path: '/v1/me',
  tags: ['auth'],
  summary: 'Get the authenticated profile',
  security: [{ bearerAuth: [] }],
  responses: {
    200: {
      description: 'Current user.',
      content: { 'application/json': { schema: MeResponseSchema } },
    },
    401: problem('Missing, malformed or expired bearer token (`UNAUTHORIZED`).'),
    403: problem('The account is deactivated (`ACCOUNT_DISABLED`).'),
    500: problem500,
  },
});

registry.registerPath({
  method: 'patch',
  path: '/v1/me',
  tags: ['auth'],
  summary: 'Update the authenticated profile',
  description: 'Only `displayName` (2-80 characters) can be changed in D2.',
  security: [{ bearerAuth: [] }],
  request: { body: jsonBody(MeUpdateRequestSchema) },
  responses: {
    200: {
      description: 'Updated user.',
      content: { 'application/json': { schema: MeResponseSchema } },
    },
    401: problem('Missing, malformed or expired bearer token (`UNAUTHORIZED`).'),
    403: problem('The account is deactivated (`ACCOUNT_DISABLED`).'),
    422: problem('Validation error, including unknown fields (`VALIDATION_ERROR`).'),
    500: problem500,
  },
});

registry.registerPath({
  method: 'delete',
  path: '/v1/me',
  tags: ['auth'],
  summary: 'Delete the authenticated account',
  description:
    'Privacy deletion: revokes every refresh token, anonymizes the user row (email, name, password and Google sub), marks it inactive and stamps `deleted_at`. Reports remain without an identifiable owner link. Access tokens stop working immediately because the account is inactive.',
  security: [{ bearerAuth: [] }],
  responses: {
    204: { description: 'Account anonymized and sessions revoked.' },
    401: problem('Missing, malformed or expired bearer token (`UNAUTHORIZED`).'),
    403: problem('The account is already deactivated (`ACCOUNT_DISABLED`).'),
    500: problem500,
  },
});

registry.registerPath({
  method: 'get',
  path: '/v1/admin/ping',
  tags: ['auth'],
  summary: '[internal] Municipal-role authorization probe',
  description:
    'Temporary D2 endpoint used to test role-based authorization: answers `{ "ok": true }` for municipal (ENTIDAD) users and 403 for citizen users. Candidate for removal in D3.',
  security: [{ bearerAuth: [] }],
  responses: {
    200: {
      description: 'Caller has the municipal role.',
      content: {
        'application/json': {
          schema: z.object({ ok: z.boolean() }).openapi({ example: { ok: true } }),
        },
      },
    },
    401: problem('Missing, malformed or expired bearer token (`UNAUTHORIZED`).'),
    403: problem('Caller is not municipal (`FORBIDDEN`).'),
    500: problem500,
  },
});
