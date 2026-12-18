import { query } from '../../db/pool.js';

/**
 * Users data access (D2).
 *
 * Role note: the D1 `user_role` enum uses lowercase values — `citizen` maps
 * 1:1 to the plan's `CIUDADANO` and `municipal` to `ENTIDAD`. The third enum
 * value (`admin`) exists in the schema but D2 never provisions it; only
 * `citizen`/`municipal` are used by application code.
 */
export type UserRole = 'citizen' | 'municipal' | 'admin';

/** Full row as stored in PostgreSQL, mapped to camelCase. */
export interface UserRow {
  readonly id: string;
  readonly email: string;
  /** Argon2id PHC string, legacy `scrypt$...` string, or null (Google-only). */
  readonly passwordHash: string | null;
  readonly googleSub: string | null;
  readonly displayName: string;
  readonly role: UserRole;
  readonly municipalDistrictCode?: string;
  readonly isActive: boolean;
  readonly deletedAt: Date | null;
  readonly createdAt: Date;
  readonly updatedAt: Date;
}

export interface CreateLocalUserInput {
  readonly email: string;
  readonly passwordHash: string;
  readonly displayName: string;
}

export interface CreateGoogleUserInput {
  readonly sub: string;
  readonly email: string;
  readonly displayName: string;
}

/**
 * Repository contract for users. Interfaces are exported so tests can inject
 * fakes; the default implementation speaks plain parameterized SQL.
 */
export interface UsersRepository {
  /** Case-insensitive lookup by email (citext); input is trimmed. */
  findByEmail(email: string): Promise<UserRow | null>;
  findByGoogleSub(sub: string): Promise<UserRow | null>;
  findById(id: string): Promise<UserRow | null>;
  /** Inserts a local (password) account with role `citizen`. */
  createLocal(input: CreateLocalUserInput): Promise<UserRow>;
  /** Inserts a Google-only account (`password_hash` null) with role `citizen`. */
  createGoogle(input: CreateGoogleUserInput): Promise<UserRow>;
  /** Overwrites the stored password hash (legacy scrypt → Argon2id upgrade). */
  updatePasswordHash(id: string, passwordHash: string): Promise<void>;
  updateDisplayName(id: string, displayName: string): Promise<UserRow>;
  /** Anonymizes and deactivates the account; returns false when it is absent. */
  deleteAccount(id: string): Promise<boolean>;
}

const USER_COLUMNS = `id,
       email,
       password_hash,
       google_sub,
       display_name,
       role,
       municipal_district_code,
       is_active,
       deleted_at,
       created_at,
       updated_at`;

interface RawUserRow {
  readonly id: string;
  readonly email: string;
  readonly password_hash: string | null;
  readonly google_sub: string | null;
  readonly display_name: string;
  readonly role: string;
  readonly municipal_district_code: string | null;
  readonly is_active: boolean;
  readonly deleted_at: Date | null;
  readonly created_at: Date;
  readonly updated_at: Date;
}

function mapRow(row: RawUserRow): UserRow {
  return {
    id: row.id,
    email: row.email,
    passwordHash: row.password_hash,
    googleSub: row.google_sub,
    displayName: row.display_name,
    // `admin` exists in the enum but is never provisioned by D2 flows.
    role: row.role as UserRole,
    ...(row.municipal_district_code ? { municipalDistrictCode: row.municipal_district_code } : {}),
    isActive: row.is_active,
    deletedAt: row.deleted_at,
    createdAt: row.created_at,
    updatedAt: row.updated_at,
  };
}

export class PgUsersRepository implements UsersRepository {
  async findByEmail(email: string): Promise<UserRow | null> {
    // citext compares case-insensitively; trimming normalizes whitespace.
    const result = await query<RawUserRow>(`SELECT ${USER_COLUMNS} FROM users WHERE email = $1`, [
      email.trim(),
    ]);
    return result.rows[0] === undefined ? null : mapRow(result.rows[0]);
  }

  async findByGoogleSub(sub: string): Promise<UserRow | null> {
    const result = await query<RawUserRow>(
      `SELECT ${USER_COLUMNS} FROM users WHERE google_sub = $1`,
      [sub],
    );
    return result.rows[0] === undefined ? null : mapRow(result.rows[0]);
  }

  async findById(id: string): Promise<UserRow | null> {
    const result = await query<RawUserRow>(`SELECT ${USER_COLUMNS} FROM users WHERE id = $1`, [id]);
    return result.rows[0] === undefined ? null : mapRow(result.rows[0]);
  }

  async createLocal(input: CreateLocalUserInput): Promise<UserRow> {
    const result = await query<RawUserRow>(
      `INSERT INTO users (email, password_hash, display_name, role)
       VALUES ($1, $2, $3, 'citizen')
       RETURNING ${USER_COLUMNS}`,
      [input.email.trim(), input.passwordHash, input.displayName.trim()],
    );
    return mapRow(
      result.rows[0] ??
        (() => {
          throw new Error('createLocal returned no row');
        })(),
    );
  }

  async createGoogle(input: CreateGoogleUserInput): Promise<UserRow> {
    const result = await query<RawUserRow>(
      `INSERT INTO users (email, google_sub, display_name, role, password_hash)
       VALUES ($1, $2, $3, 'citizen', NULL)
       RETURNING ${USER_COLUMNS}`,
      [input.email.trim(), input.sub, input.displayName.trim()],
    );
    return mapRow(
      result.rows[0] ??
        (() => {
          throw new Error('createGoogle returned no row');
        })(),
    );
  }

  async updatePasswordHash(id: string, passwordHash: string): Promise<void> {
    await query('UPDATE users SET password_hash = $2 WHERE id = $1', [id, passwordHash]);
  }

  async updateDisplayName(id: string, displayName: string): Promise<UserRow> {
    const result = await query<RawUserRow>(
      `UPDATE users SET display_name = $2 WHERE id = $1
       RETURNING ${USER_COLUMNS}`,
      [id, displayName.trim()],
    );
    return result.rows[0] === undefined
      ? (() => {
          throw new Error('updateDisplayName returned no row');
        })()
      : mapRow(result.rows[0]);
  }

  async deleteAccount(id: string): Promise<boolean> {
    const result = await query(
      `UPDATE users
          SET email = 'deleted+' || id::text || '@deleted.invalid',
              display_name = 'Cuenta eliminada',
              password_hash = NULL,
              google_sub = NULL,
              is_active = false,
              deleted_at = now(),
              updated_at = now()
        WHERE id = $1`,
      [id],
    );
    return (result.rowCount ?? 0) > 0;
  }
}
