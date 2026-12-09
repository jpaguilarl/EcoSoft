import { randomBytes, scrypt as scryptCallback } from 'node:crypto';
import { describe, expect, it } from 'vitest';
import {
  ARGON2_PROFILE,
  PASSWORD_MAX_LENGTH,
  PASSWORD_MIN_LENGTH,
  hashPassword,
  validatePasswordPolicy,
  verifyPassword,
} from '../src/modules/auth/password.js';

const SCRYPT_KEY_LENGTH = 64;
const SCRYPT_OPTIONS = { N: 16_384, r: 8, p: 1, maxmem: 64 * 1024 * 1024 } as const;

/** Builds a legacy D1 seed hash: `scrypt$<salt b64>$<key b64>`. */
function legacyScryptHash(password: string, salt: Buffer): Promise<string> {
  return new Promise((resolve, reject) => {
    scryptCallback(password, salt, SCRYPT_KEY_LENGTH, SCRYPT_OPTIONS, (error, key) => {
      if (error !== null) reject(error);
      else resolve(`scrypt$${salt.toString('base64')}$${key.toString('base64')}`);
    });
  });
}

describe('hashPassword', () => {
  it('produces an Argon2id PHC string with the D2 profile', async () => {
    const hash = await hashPassword('SamplePassword7!');

    expect(hash).toMatch(/^\$argon2id\$v=19\$m=19456,t=2,p=1\$/);
    expect(hash.startsWith('$argon2id$')).toBe(true);
    expect(ARGON2_PROFILE).toEqual({ memoryCost: 19_456, timeCost: 2, parallelism: 1 });
  });

  it('produces different hashes for the same password (random salt)', async () => {
    const first = await hashPassword('SamplePassword7!');
    const second = await hashPassword('SamplePassword7!');
    expect(first).not.toBe(second);
  });
});

describe('verifyPassword', () => {
  it('accepts the correct password against an Argon2id hash', async () => {
    const hash = await hashPassword('Correct-Horse-9');
    expect(await verifyPassword(hash, 'Correct-Horse-9')).toEqual({ valid: true, legacy: false });
  });

  it('rejects a wrong password against an Argon2id hash', async () => {
    const hash = await hashPassword('Correct-Horse-9');
    expect(await verifyPassword(hash, 'wrong-password-1')).toEqual({ valid: false, legacy: false });
  });

  it('rejects malformed hash strings without throwing', async () => {
    expect(await verifyPassword('not-a-hash', 'whatever-1')).toEqual({
      valid: false,
      legacy: false,
    });
  });

  it('verifies the legacy D1 scrypt format and flags it as legacy', async () => {
    const hash = await legacyScryptHash('SamplePassword7!', randomBytes(16));
    expect(hash).toMatch(/^scrypt\$[A-Za-z0-9+/=]+\$[A-Za-z0-9+/=]+$/);
    expect(await verifyPassword(hash, 'SamplePassword7!')).toEqual({ valid: true, legacy: true });
  });

  it('rejects a wrong password against a legacy scrypt hash', async () => {
    const hash = await legacyScryptHash('SamplePassword7!', randomBytes(16));
    expect(await verifyPassword(hash, 'not-my-password-1')).toEqual({
      valid: false,
      legacy: true,
    });
  });

  it('rejects a truncated legacy hash without throwing', async () => {
    expect(await verifyPassword('scrypt$onlytwo', 'whatever-1')).toEqual({
      valid: false,
      legacy: true,
    });
  });
});

describe('validatePasswordPolicy', () => {
  it('accepts a policy-compliant password', () => {
    expect(validatePasswordPolicy('unaClaveLarga1').valid).toBe(true);
  });

  it('rejects passwords shorter than 10 characters', () => {
    const result = validatePasswordPolicy('a1b2c3');
    expect(result.valid).toBe(false);
    expect(result.errors).toEqual(
      expect.arrayContaining([
        expect.objectContaining({
          path: 'password',
          message: expect.stringContaining(`at least ${PASSWORD_MIN_LENGTH}`),
        }),
      ]),
    );
  });

  it('rejects passwords longer than 128 characters', () => {
    const long = `a1${'a'.repeat(PASSWORD_MAX_LENGTH)}`;
    const result = validatePasswordPolicy(long);
    expect(result.valid).toBe(false);
    expect(result.errors).toEqual(
      expect.arrayContaining([
        expect.objectContaining({
          path: 'password',
          message: expect.stringContaining(`at most ${PASSWORD_MAX_LENGTH}`),
        }),
      ]),
    );
  });

  it('rejects passwords without a letter', () => {
    const result = validatePasswordPolicy('123456789012');
    expect(result.valid).toBe(false);
    expect(result.errors).toEqual(
      expect.arrayContaining([
        expect.objectContaining({ message: expect.stringContaining('letter') }),
      ]),
    );
  });

  it('rejects passwords without a digit', () => {
    const result = validatePasswordPolicy('abcdefghijk');
    expect(result.valid).toBe(false);
    expect(result.errors).toEqual(
      expect.arrayContaining([
        expect.objectContaining({ message: expect.stringContaining('digit') }),
      ]),
    );
  });

  it('rejects common passwords (case-insensitive)', () => {
    expect(validatePasswordPolicy('Password123').valid).toBe(false);
    expect(validatePasswordPolicy('qwerty123').valid).toBe(false);
    expect(validatePasswordPolicy('PASSWORD123').valid).toBe(false);
    expect(validatePasswordPolicy('password').valid).toBe(false);
  });

  it('reports every violated rule at once', () => {
    const result = validatePasswordPolicy('short');
    expect(result.valid).toBe(false);
    expect(result.errors.length).toBe(2);
    expect(result.errors).toEqual(
      expect.arrayContaining([
        expect.objectContaining({ message: expect.stringContaining('at least 8') }),
        expect.objectContaining({ message: expect.stringContaining('one digit') }),
      ]),
    );
  });
});
