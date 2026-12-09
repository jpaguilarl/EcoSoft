import type { Request, Response } from 'express';
import { Router } from 'express';
import { z } from 'zod';
import { AppError, type ProblemFieldError } from '../../lib/http-error.js';
import {
  AuthService,
  toMeResponse,
  type MeResponse,
  type SessionResponse,
} from './auth.service.js';
import {
  GoogleAuthRequestSchema,
  LoginRequestSchema,
  LogoutRequestSchema,
  MeUpdateRequestSchema,
  RefreshRequestSchema,
  RegisterRequestSchema,
} from './auth.schemas.js';
import type { GoogleIdTokenVerifier } from './google.js';
import { verifyAccessToken } from './jwt.js';
import { createRequireAuth, requireRole, type AuthContext } from './middleware.js';
import type { RateLimiter } from './rate-limit.js';
import type { RefreshTokensRepository } from './refresh-tokens.repository.js';
import type { UsersRepository } from './users.repository.js';

/**
 * D2 authentication routes, mounted at `/v1` by `createApp`.
 *
 * Bodies are validated with the same Zod schemas published in OpenAPI.
 * Validation failures answer 422 (plan contract); the global handler keeps
 * 400 for other modules. Responses are camelCase; errors are RFC 9457
 * problem documents.
 */
export interface AuthRouterDeps {
  readonly users: UsersRepository;
  readonly refreshTokens: RefreshTokensRepository;
  /** HS256 signing secret (`config.jwtSecret`). */
  readonly jwtSecret: string;
  /** Google Web client ID; empty disables POST /v1/auth/google (500). */
  readonly googleWebClientId: string;
  readonly verifyGoogleIdToken: GoogleIdTokenVerifier;
  readonly rateLimiter: RateLimiter;
}

const EmailSchema = z.string().trim().toLowerCase().pipe(z.email('email must be a valid address'));

/** Published request schemas with normalized (trimmed, lowercased) emails. */
const Requests = {
  register: RegisterRequestSchema.extend({ email: EmailSchema }),
  login: LoginRequestSchema.extend({ email: EmailSchema }),
  google: GoogleAuthRequestSchema,
  refresh: RefreshRequestSchema,
  logout: LogoutRequestSchema,
  meUpdate: MeUpdateRequestSchema,
} as const;

/** Validates a body; auth routes answer 422 for any validation failure. */
function parseBody<T extends z.ZodType>(schema: T, value: unknown): z.output<T> {
  const result = schema.safeParse(value);
  if (!result.success) {
    const errors: ProblemFieldError[] = result.error.issues.map((issue) => ({
      path: issue.path.map((segment) => String(segment)).join('.'),
      message: issue.message,
      code: issue.code,
    }));
    throw new AppError('VALIDATION_ERROR', 'The request payload is invalid.', {
      status: 422,
      errors,
    });
  }
  return result.data;
}

function userAgentOf(req: Request): string | null {
  const header = req.headers['user-agent'];
  return typeof header === 'string' && header !== '' ? header : null;
}

/** Throws a 429 problem (with `Retry-After`) when the decision denies. */
function rejectWhenLimited(
  res: Response,
  decision: { readonly allowed: boolean; readonly retryAfterSeconds: number },
  detail: string,
): void {
  if (decision.allowed) return;
  res.setHeader('Retry-After', String(decision.retryAfterSeconds));
  throw new AppError('RATE_LIMITED', detail);
}

export function createAuthRouter(deps: AuthRouterDeps): Router {
  const service = new AuthService({
    users: deps.users,
    refreshTokens: deps.refreshTokens,
    jwtSecret: deps.jwtSecret,
  });
  const requireAuth = createRequireAuth({ users: deps.users, jwtSecret: deps.jwtSecret });

  const router = Router();

  router.get('/auth/providers', (_req, res) => {
    res.setHeader('Cache-Control', 'no-store');
    res.json({ googleWebClientId: deps.googleWebClientId || null });
  });

  router.post('/auth/register', async (req, res) => {
    rejectWhenLimited(
      res,
      deps.rateLimiter.hit(`register:${req.ip}`),
      'Too many registration attempts. Try again later.',
    );
    const body = parseBody(Requests.register, req.body);
    if (body.acceptedPrivacy !== true) {
      throw new AppError(
        'VALIDATION_ERROR',
        'You must accept the privacy policy to create an account.',
        {
          status: 422,
          errors: [{ path: 'acceptedPrivacy', message: 'must be true' }],
        },
      );
    }
    const dateParts = new Intl.DateTimeFormat('en-CA', {
      timeZone: 'America/Lima',
      year: 'numeric',
      month: '2-digit',
      day: '2-digit',
    }).formatToParts(new Date());
    const year = Number(dateParts.find((part) => part.type === 'year')!.value);
    const month = dateParts.find((part) => part.type === 'month')!.value;
    const day = dateParts.find((part) => part.type === 'day')!.value;
    if (body.birthDate > `${year - 14}-${month}-${day}`) {
      throw new AppError('VALIDATION_ERROR', 'Debes tener al menos 14 años.', {
        status: 422,
        errors: [{ path: 'birthDate', message: 'Debe tener al menos 14 años.' }],
      });
    }
    if (!body.acceptedTerms) {
      throw new AppError('VALIDATION_ERROR', 'Acepta las normas de convivencia.', {
        status: 422,
        errors: [{ path: 'acceptedTerms', message: 'Debe ser aceptado.' }],
      });
    }
    const displayName = `${body.firstName} ${body.lastName}`;
    if (displayName.length > 80)
      throw new AppError('VALIDATION_ERROR', 'Tu nombre completo supera los 80 caracteres.');
    const session: SessionResponse = await service.register(
      { email: body.email, password: body.password, displayName },
      { userAgent: userAgentOf(req) },
    );
    res.status(201).json(session);
  });

  router.post('/auth/login', async (req, res) => {
    const body = parseBody(Requests.login, req.body);
    // Keyed by IP + email (lowercase); only failed attempts consume the window.
    const key = `login:${req.ip}:${body.email}`;
    rejectWhenLimited(
      res,
      deps.rateLimiter.check(key),
      'Too many login attempts. Try again later.',
    );
    try {
      const session = await service.login(body, { userAgent: userAgentOf(req) });
      res.status(200).json(session);
    } catch (error) {
      if (error instanceof AppError && error.code === 'INVALID_CREDENTIALS') {
        deps.rateLimiter.record(key);
      }
      throw error;
    }
  });

  router.post('/auth/google', async (req, res) => {
    rejectWhenLimited(
      res,
      deps.rateLimiter.hit(`google:${req.ip}`),
      'Too many Google sign-in attempts. Try again later.',
    );
    if (deps.googleWebClientId === '') {
      // Fixed message: nothing about server internals is disclosed.
      throw new AppError('INTERNAL', 'Google sign-in is not configured on the server');
    }
    const body = parseBody(Requests.google, req.body);
    const profile = await deps.verifyGoogleIdToken.verify(body.idToken);
    const outcome = await service.loginWithGoogle(profile, { userAgent: userAgentOf(req) });
    res.status(outcome.status === 'created' ? 201 : 200).json(outcome.session);
  });

  router.post('/auth/refresh', async (req, res) => {
    const body = parseBody(Requests.refresh, req.body);
    const session = await service.refresh(body.refreshToken, { userAgent: userAgentOf(req) });
    res.status(200).json(session);
  });

  router.post('/auth/logout', async (req, res) => {
    const body = parseBody(Requests.logout, req.body ?? {});

    // Bearer verification is best-effort: logout stays usable with a body
    // token even when the access token is expired or absent.
    let auth: AuthContext | undefined;
    const header = req.headers.authorization;
    if (typeof header === 'string' && header.startsWith('Bearer ')) {
      const token = header.slice('Bearer '.length).trim();
      if (token !== '') {
        try {
          const payload = await verifyAccessToken(token, deps.jwtSecret);
          auth = { userId: payload.userId, role: payload.role, jti: payload.jti };
        } catch {
          auth = undefined;
        }
      }
    }

    if (body.refreshToken === undefined && auth === undefined) {
      throw new AppError(
        'UNAUTHORIZED',
        'Provide a valid bearer token or a refresh token to log out.',
      );
    }

    await service.logout(
      body.refreshToken === undefined ? {} : { refreshToken: body.refreshToken },
      auth,
    );
    res.status(204).send();
  });

  router.get('/me', requireAuth, async (req, res) => {
    const user = req.authUser;
    if (user === undefined) {
      throw new AppError('UNAUTHORIZED', 'Missing bearer token.');
    }
    const response: MeResponse = toMeResponse(user);
    res.status(200).json(response);
  });

  router.delete('/me', requireAuth, async (req, res) => {
    const user = req.authUser;
    if (user === undefined) {
      throw new AppError('UNAUTHORIZED', 'Missing bearer token.');
    }
    await service.deleteAccount(user.id);
    res.status(204).send();
  });

  router.patch('/me', requireAuth, async (req, res) => {
    const user = req.authUser;
    if (user === undefined) {
      throw new AppError('UNAUTHORIZED', 'Missing bearer token.');
    }
    const body = parseBody(Requests.meUpdate, req.body);
    const updated = await deps.users.updateDisplayName(user.id, body.displayName);
    res.status(200).json(toMeResponse(updated));
  });

  // Temporary authorization probe for D2 tests; candidate for removal in D3.
  router.get('/admin/ping', requireAuth, requireRole('municipal'), (_req, res) => {
    res.status(200).json({ ok: true });
  });

  return router;
}
