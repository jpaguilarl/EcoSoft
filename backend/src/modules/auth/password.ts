import { hash as argon2Hash, verify as argon2Verify, type Algorithm } from '@node-rs/argon2';
import { scrypt as scryptCallback, timingSafeEqual } from 'node:crypto';
import type { ProblemFieldError } from '../../lib/http-error.js';
import { COMMON_PASSWORDS } from './common-passwords.js';

/**
 * Password hashing and policy (D2).
 *
 * New hashes use Argon2id with the OWASP-recommended profile
 * (memoryCost 19456 KiB, timeCost 2, parallelism 1), stored in PHC string
 * format: `$argon2id$v=19$m=19456,t=2,p=1$<salt>$<hash>`.
 *
 * D1 seeded users with Node's `scrypt` in the legacy format
 * `scrypt$<salt base64>$<key base64>` (N=16384, r=8, p=1, keylen 64). That
 * format remains verifiable; the service upgrades it to Argon2id after a
 * successful login.
 */

/** Argon2id parameters (OWASP m=19456/t=2/p=1). Exported for tests. */
export const ARGON2_PROFILE = {
  memoryCost: 19_456,
  timeCost: 2,
  parallelism: 1,
} as const;

/**
 * `Algorithm` is an ambient const enum and cannot be referenced at runtime
 * with `verbatimModuleSyntax`; its Argon2id member equals 2.
 */
const ARGON2_ALGORITHM = 2 as Algorithm;

export const PASSWORD_MIN_LENGTH = 8;
export const PASSWORD_MAX_LENGTH = 128;

/** Legacy D1 scrypt parameters. */
const SCRYPT_KEY_LENGTH = 64;
const SCRYPT_OPTIONS = { N: 16_384, r: 8, p: 1, maxmem: 64 * 1024 * 1024 } as const;
const LEGACY_SCRYPT_PREFIX = 'scrypt$';

export interface PasswordVerification {
  /** Whether the password matches the stored hash. */
  readonly valid: boolean;
  /** True when the stored hash uses the legacy D1 scrypt format. */
  readonly legacy: boolean;
}

/** Hashes a password with Argon2id (PHC string format). */
export function hashPassword(password: string): Promise<string> {
  return argon2Hash(password, { ...ARGON2_PROFILE, algorithm: ARGON2_ALGORITHM });
}

/**
 * Verifies a password against a stored hash in constant time.
 *
 * Supports both Argon2id (current) and the legacy D1 `scrypt$salt$key`
 * format. Malformed or unknown hash formats verify to `false` instead of
 * throwing so login always answers with the generic invalid-credentials
 * problem.
 */
export async function verifyPassword(
  hash: string,
  password: string,
): Promise<PasswordVerification> {
  if (hash.startsWith(LEGACY_SCRYPT_PREFIX)) {
    return { valid: await verifyLegacyScrypt(hash, password), legacy: true };
  }

  let valid = false;
  try {
    valid = await argon2Verify(hash, password);
  } catch {
    // Unknown PHC format or truncated hash: treat as a failed verification.
    valid = false;
  }
  return { valid, legacy: false };
}

function scryptDerive(password: string, salt: Buffer): Promise<Buffer> {
  return new Promise((resolve, reject) => {
    scryptCallback(password, salt, SCRYPT_KEY_LENGTH, SCRYPT_OPTIONS, (error, key) => {
      if (error !== null) reject(error);
      else resolve(key);
    });
  });
}

async function verifyLegacyScrypt(stored: string, password: string): Promise<boolean> {
  const parts = stored.split('$');
  if (parts.length !== 3) return false;

  const salt = Buffer.from(parts[1] ?? '', 'base64');
  const expected = Buffer.from(parts[2] ?? '', 'base64');
  if (salt.length === 0 || expected.length !== SCRYPT_KEY_LENGTH) return false;

  try {
    const derived = await scryptDerive(password, salt);
    return timingSafeEqual(derived, expected);
  } catch {
    return false;
  }
}

export interface PasswordPolicyResult {
  readonly valid: boolean;
  readonly errors: readonly ProblemFieldError[];
}

/**
 * Registration password policy: 8–128 characters, at least one letter and
 * one digit, and not present in the embedded common-password list.
 */
export function validatePasswordPolicy(password: string): PasswordPolicyResult {
  const errors: ProblemFieldError[] = [];

  if (password.length < PASSWORD_MIN_LENGTH) {
    errors.push({
      path: 'password',
      message: `must be at least ${PASSWORD_MIN_LENGTH} characters long`,
    });
  } else if (password.length > PASSWORD_MAX_LENGTH) {
    errors.push({
      path: 'password',
      message: `must be at most ${PASSWORD_MAX_LENGTH} characters long`,
    });
  }

  if (!/\p{L}/u.test(password)) {
    errors.push({ path: 'password', message: 'must contain at least one letter' });
  }
  if (!/\p{N}/u.test(password)) {
    errors.push({ path: 'password', message: 'must contain at least one digit' });
  }
  if (COMMON_PASSWORDS.has(password.trim().toLowerCase())) {
    errors.push({ path: 'password', message: 'must not be a commonly used password' });
  }

  return { valid: errors.length === 0, errors };
}
