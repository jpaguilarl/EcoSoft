import { z } from 'zod';
import { query } from '../../db/pool.js';
import type { Logger } from '../../lib/logger.js';

const accountSchema = z.strictObject({
  email: z
    .email()
    .max(254)
    .transform((email) => email.toLowerCase()),
  displayName: z.string().trim().min(2).max(80),
  passwordHash: z
    .string()
    .regex(/^\$argon2id\$v=19\$m=19456,t=2,p=1\$[A-Za-z0-9+/]{22}\$[A-Za-z0-9+/]{43}$/),
});

/** Run by the service operator through a private deployment variable. */
export async function provisionMunicipalAccount(
  input: string | undefined,
  logger: Logger,
): Promise<void> {
  if (!input?.trim()) return;
  const values = z
    .string()
    .transform((value, context) => {
      try {
        return JSON.parse(value) as unknown;
      } catch {
        context.addIssue({ code: 'custom', message: 'Invalid provisioning JSON' });
        return z.NEVER;
      }
    })
    .pipe(accountSchema)
    .safeParse(input);
  if (!values.success) {
    logger.error('Invalid municipal provisioning configuration');
    return;
  }
  const { email, passwordHash, displayName } = values.data;
  const created = await query(
    `INSERT INTO users (email, display_name, password_hash, role)
     VALUES ($1, $2, $3, 'municipal')
     ON CONFLICT (email) DO NOTHING`,
    [email, displayName, passwordHash],
  );
  if (created.rowCount === 1) {
    logger.info('Municipal account provisioned');
  } else {
    logger.info('Municipal account provisioning skipped because the email already exists');
  }
}
