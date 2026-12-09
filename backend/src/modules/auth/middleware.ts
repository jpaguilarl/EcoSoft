import type { Request, RequestHandler, Response } from 'express';
import { AppError } from '../../lib/http-error.js';
import { verifyAccessToken, type AccessTokenPayload } from './jwt.js';
import type { UserRow, UserRole, UsersRepository } from './users.repository.js';

/**
 * Authentication middleware (D2).
 *
 * `requireAuth` validates the `Authorization: Bearer` header, loads the user
 * row and attaches both the token claims (`req.auth`) and the row
 * (`req.authUser`) for downstream handlers. `requireRole` gates on the
 * `citizen`/`municipal` role loaded by `requireAuth`.
 */
export interface AuthContext {
  readonly userId: string;
  readonly role: UserRole;
  readonly jti: string;
}

declare module 'express-serve-static-core' {
  interface Request {
    /** Access-token claims; set by `requireAuth`. */
    auth?: AuthContext;
    /** User row loaded by `requireAuth` (includes `is_active`). */
    authUser?: UserRow;
  }
}

export interface RequireAuthDeps {
  readonly users: UsersRepository;
  readonly jwtSecret: string;
}

const MISSING_TOKEN_DETAIL = 'Missing bearer token.';
const INVALID_TOKEN_DETAIL = 'Invalid or expired access token.';

function extractBearerToken(req: Request): string | null {
  const header = req.headers.authorization;
  if (typeof header !== 'string') return null;
  if (!header.startsWith('Bearer ')) return null;
  const token = header.slice('Bearer '.length).trim();
  return token === '' ? null : token;
}

/** Factory: builds the `requireAuth` middleware bound to a repository. */
export function createRequireAuth(deps: RequireAuthDeps): RequestHandler {
  return async (req, _res: Response, next) => {
    try {
      const token = extractBearerToken(req);
      if (token === null) {
        throw new AppError('UNAUTHORIZED', MISSING_TOKEN_DETAIL);
      }

      let payload: AccessTokenPayload;
      try {
        payload = await verifyAccessToken(token, deps.jwtSecret);
      } catch (error) {
        // `verifyAccessToken` already maps failures to a generic 401 problem.
        next(
          error instanceof AppError ? error : new AppError('UNAUTHORIZED', INVALID_TOKEN_DETAIL),
        );
        return;
      }

      const user = await deps.users.findById(payload.userId);
      if (user === null) {
        // The token is technically valid but no longer matches a live user.
        throw new AppError('UNAUTHORIZED', INVALID_TOKEN_DETAIL);
      }
      if (!user.isActive) {
        throw new AppError('ACCOUNT_DISABLED', 'This account has been deactivated.');
      }

      req.auth = { userId: payload.userId, role: user.role, jti: payload.jti };
      req.authUser = user;
      next();
    } catch (error) {
      next(error);
    }
  };
}

/** Factory: builds a middleware that requires exactly the given role. */
export function requireRole(role: UserRole): RequestHandler {
  return (req, _res, next) => {
    const user = req.authUser;
    if (user === undefined) {
      next(new AppError('UNAUTHORIZED', MISSING_TOKEN_DETAIL));
      return;
    }
    if (user.role !== role && !(role === 'municipal' && user.role === 'admin')) {
      next(new AppError('FORBIDDEN', 'You do not have permission to perform this action.'));
      return;
    }
    next();
  };
}
