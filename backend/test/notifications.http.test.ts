import { randomUUID } from 'node:crypto';
import request from 'supertest';
import { describe, expect, it } from 'vitest';
import { createApp } from '../src/app.js';
import type { AppConfig } from '../src/config/env.js';
import { AppError } from '../src/lib/http-error.js';
import { silentLogger } from '../src/lib/logger.js';
import type {
  InsertRefreshTokenInput,
  RefreshTokenRow,
  RotateSuccessorInput,
} from '../src/modules/auth/refresh-tokens.repository.js';
import type {
  NotificationsRepository,
  NotificationItem,
  NotificationPage,
} from '../src/modules/notifications/notifications.repository.js';
import type {
  CreateLocalUserInput,
  CreateGoogleUserInput,
  UserRow,
  UsersRepository,
} from '../src/modules/auth/users.repository.js';
import { buildTestConfig } from './fixtures/config.js';

class FakeUsersRepository implements UsersRepository {
  private readonly byId = new Map<string, UserRow>();
  private readonly idByEmail = new Map<string, string>();

  async findByEmail(email: string): Promise<UserRow | null> {
    const id = this.idByEmail.get(email.trim().toLowerCase());
    return id === undefined ? null : (this.byId.get(id) ?? null);
  }

  async findByGoogleSub(): Promise<UserRow | null> {
    return null;
  }

  async findById(id: string): Promise<UserRow | null> {
    return this.byId.get(id) ?? null;
  }

  async createLocal(input: CreateLocalUserInput): Promise<UserRow> {
    const row: UserRow = {
      id: randomUUID(),
      email: input.email.trim().toLowerCase(),
      passwordHash: input.passwordHash,
      googleSub: null,
      displayName: input.displayName.trim(),
      role: 'citizen',
      isActive: true,
      deletedAt: null,
      createdAt: new Date(),
      updatedAt: new Date(),
    };
    this.byId.set(row.id, row);
    this.idByEmail.set(row.email, row.id);
    return row;
  }

  async createGoogle(input: CreateGoogleUserInput): Promise<UserRow> {
    const row: UserRow = {
      id: randomUUID(),
      email: input.email.trim().toLowerCase(),
      passwordHash: null,
      googleSub: input.sub,
      displayName: input.displayName.trim(),
      role: 'citizen',
      isActive: true,
      deletedAt: null,
      createdAt: new Date(),
      updatedAt: new Date(),
    };
    this.byId.set(row.id, row);
    this.idByEmail.set(row.email, row.id);
    return row;
  }

  async updatePasswordHash(): Promise<void> {}

  async updateDisplayName(id: string, displayName: string): Promise<UserRow> {
    const row = this.byId.get(id);
    if (row === undefined) throw new Error('unknown user');
    const updated = { ...row, displayName };
    this.byId.set(id, updated);
    return updated;
  }

  async deleteAccount(id: string): Promise<boolean> {
    return this.byId.delete(id);
  }
}

class FakeNotificationsRepository implements NotificationsRepository {
  readonly devices = new Map<string, { userId: string; active: boolean }>();
  private items: NotificationItem[] = [];
  private readonly owners = new Map<string, string>();

  seed(entries: ReadonlyArray<NotificationItem & { owner: string }>): void {
    this.items = entries.map(({ owner, ...item }) => {
      this.owners.set(item.id, owner);
      return item;
    });
  }

  async registerDevice(userId: string, input: { fcmToken: string }): Promise<void> {
    this.devices.set(input.fcmToken, { userId, active: true });
  }

  async deactivateDevice(userId: string, fcmToken: string): Promise<void> {
    const current = this.devices.get(fcmToken);
    if (current !== undefined && current.userId === userId) {
      this.devices.set(fcmToken, { ...current, active: false });
    }
  }

  async list(userId: string, page: number, pageSize: number): Promise<NotificationPage> {
    const owned = this.items.filter((item) => this.owners.get(item.id) === userId);
    return {
      items: owned.slice((page - 1) * pageSize, page * pageSize),
      page,
      pageSize,
      total: owned.length,
      unreadCount: owned.filter((item) => item.readAt === null).length,
    };
  }

  async markRead(userId: string, notificationId: string): Promise<boolean> {
    if (this.owners.get(notificationId) !== userId) return false;
    const index = this.items.findIndex((item) => item.id === notificationId);
    if (index === -1) return false;
    this.items[index] = { ...this.items[index]!, readAt: new Date() };
    return true;
  }

  async markAllRead(userId: string): Promise<number> {
    let count = 0;
    this.items = this.items.map((item) => {
      if (this.owners.get(item.id) !== userId || item.readAt !== null) return item;
      count += 1;
      return { ...item, readAt: new Date() };
    });
    return count;
  }

  async unreadCount(userId: string): Promise<number> {
    return this.items.filter((item) => this.owners.get(item.id) === userId && item.readAt === null)
      .length;
  }
}

class FakeRefreshTokensRepository {
  private readonly byId = new Map<string, RefreshTokenRow>();

  async findByHash(tokenHash: Buffer): Promise<RefreshTokenRow | null> {
    for (const row of this.byId.values()) {
      if (row.tokenHash.equals(tokenHash)) return row;
    }
    return null;
  }

  async insert(input: InsertRefreshTokenInput): Promise<RefreshTokenRow> {
    const row: RefreshTokenRow = {
      id: randomUUID(),
      userId: input.userId,
      tokenHash: input.tokenHash,
      familyId: input.familyId,
      expiresAt: input.expiresAt,
      revokedAt: null,
      replacedBy: null,
      userAgent: input.userAgent ?? null,
      createdAt: new Date(),
    };
    this.byId.set(row.id, row);
    return row;
  }

  async revokeFamily(familyId: string): Promise<number> {
    let count = 0;
    for (const [id, row] of this.byId) {
      if (row.familyId === familyId && row.revokedAt === null) {
        this.byId.set(id, { ...row, revokedAt: new Date() });
        count += 1;
      }
    }
    return count;
  }

  async revokeAllForUser(userId: string): Promise<number> {
    let count = 0;
    for (const [id, row] of this.byId) {
      if (row.userId === userId && row.revokedAt === null) {
        this.byId.set(id, { ...row, revokedAt: new Date() });
        count += 1;
      }
    }
    return count;
  }

  async rotate(
    previous: RefreshTokenRow,
    successor: RotateSuccessorInput,
  ): Promise<RefreshTokenRow> {
    const current = this.byId.get(previous.id);
    if (current === undefined) {
      throw new AppError('INVALID_REFRESH_TOKEN', 'The refresh token is invalid.');
    }
    if (current.revokedAt !== null) {
      await this.revokeFamily(current.familyId);
      throw new AppError('TOKEN_REUSED', 'This refresh token was already used.');
    }
    const created: RefreshTokenRow = {
      id: randomUUID(),
      userId: current.userId,
      tokenHash: successor.tokenHash,
      familyId: current.familyId,
      expiresAt: successor.expiresAt,
      revokedAt: null,
      replacedBy: null,
      userAgent: successor.userAgent ?? null,
      createdAt: new Date(),
    };
    this.byId.set(created.id, created);
    this.byId.set(current.id, { ...current, revokedAt: new Date(), replacedBy: created.id });
    return created;
  }
}

const healthyCheck = async (): Promise<{ ok: boolean; latencyMs: number }> => ({
  ok: true,
  latencyMs: 1,
});

function buildApp(config: Partial<AppConfig> = {}, repository?: FakeNotificationsRepository) {
  const users = new FakeUsersRepository();
  const refreshTokens = new FakeRefreshTokensRepository();
  const notifications = repository ?? new FakeNotificationsRepository();
  const app = createApp({
    config: buildTestConfig(config),
    logger: silentLogger(),
    checkDatabase: healthyCheck,
    checkStorage: healthyCheck,
    auth: { users, refreshTokens },
    notifications: { repository: notifications },
  });
  return { app, users, notifications };
}

async function tokenFor(app: ReturnType<typeof createApp>) {
  const email = `ana-${randomUUID()}@example.com`;
  const response = await request(app)
    .post('/v1/auth/register')
    .send({
      email,
      password: 'unaClaveLarga1',
      displayName: 'Ana',
      firstName: 'Ana',
      lastName: 'García',
      birthDate: '2000-01-01',
      acceptedTerms: true,
      acceptedPrivacy: true,
    })
    .expect(201);
  return { token: response.body.accessToken as string, userId: response.body.user.id as string };
}

describe('notifications API (D8)', () => {
  it('registers and deactivates device tokens idempotently', async () => {
    const repository = new FakeNotificationsRepository();
    const { app } = buildApp({}, repository);
    const session = await tokenFor(app);

    await request(app)
      .post('/v1/devices')
      .set('Authorization', `Bearer ${session.token}`)
      .send({ fcmToken: 'token-aaaaaaaaaa' })
      .expect(204);
    // Idempotent upsert.
    await request(app)
      .post('/v1/devices')
      .set('Authorization', `Bearer ${session.token}`)
      .send({ fcmToken: 'token-aaaaaaaaaa', platform: 'android' })
      .expect(204);
    expect(repository.devices.get('token-aaaaaaaaaa')).toEqual({
      userId: session.userId,
      active: true,
    });

    await request(app)
      .delete('/v1/devices/token-aaaaaaaaaa')
      .set('Authorization', `Bearer ${session.token}`)
      .expect(204);
    expect(repository.devices.get('token-aaaaaaaaaa')?.active).toBe(false);
    // Idempotent delete.
    await request(app)
      .delete('/v1/devices/token-aaaaaaaaaa')
      .set('Authorization', `Bearer ${session.token}`)
      .expect(204);
  });

  it('answers 401 without a bearer token and 422 with a short token', async () => {
    const { app } = buildApp();

    await request(app).post('/v1/devices').send({ fcmToken: 'token-aaaaaaaaaa' }).expect(401);
    await request(app)
      .post('/v1/devices')
      .set('Authorization', 'Bearer nope')
      .send({ fcmToken: 'short' })
      .expect(401);

    const withAuth = buildApp();
    const session = await tokenFor(withAuth.app);
    await request(withAuth.app)
      .delete('/v1/devices/short')
      .set('Authorization', `Bearer ${session.token}`)
      .expect(422);
  });

  it('lists notifications with unreadCount, marks one and all as read', async () => {
    const repository = new FakeNotificationsRepository();
    const { app } = buildApp({}, repository);
    const session = await tokenFor(app);
    const other = await tokenFor(app);

    repository.seed([
      {
        owner: session.userId,
        id: randomUUID(),
        type: 'report_status',
        title: 'Tu reporte está en atención',
        body: 'Tu reporte de Escombros pasó a En atención.',
        reportId: randomUUID(),
        readAt: null,
        createdAt: new Date('2026-12-01T10:00:00Z'),
      },
      {
        owner: session.userId,
        id: randomUUID(),
        type: 'report_status',
        title: 'Tu reporte fue resuelto',
        body: 'Gracias por reportar.',
        reportId: null,
        readAt: new Date('2026-12-02T10:00:00Z'),
        createdAt: new Date('2026-12-02T09:00:00Z'),
      },
      {
        owner: other.userId,
        id: randomUUID(),
        type: 'report_status',
        title: 'Otro dueño',
        body: 'No debe aparecer.',
        reportId: null,
        readAt: null,
        createdAt: new Date(),
      },
    ]);

    const list = await request(app)
      .get('/v1/notifications')
      .set('Authorization', `Bearer ${session.token}`)
      .expect(200);
    expect(list.body.total).toBe(2);
    expect(list.body.unreadCount).toBe(1);
    expect(list.body.items).toHaveLength(2);

    const firstId = list.body.items[0].id as string;
    await request(app)
      .patch(`/v1/notifications/${firstId}/read`)
      .set('Authorization', `Bearer ${session.token}`)
      .expect(204);
    // Idempotent.
    await request(app)
      .patch(`/v1/notifications/${firstId}/read`)
      .set('Authorization', `Bearer ${session.token}`)
      .expect(204);

    await request(app)
      .post('/v1/notifications/read-all')
      .set('Authorization', `Bearer ${session.token}`)
      .expect(204);
    const count = await request(app)
      .get('/v1/notifications/unread-count')
      .set('Authorization', `Bearer ${session.token}`)
      .expect(200);
    expect(count.body.count).toBe(0);
  });

  it("another user's notification answers 404 on mark-read", async () => {
    const repository = new FakeNotificationsRepository();
    const { app } = buildApp({}, repository);
    const session = await tokenFor(app);
    const other = await tokenFor(app);
    const otherNotificationId = randomUUID();
    repository.seed([
      {
        owner: other.userId,
        id: otherNotificationId,
        type: 'report_status',
        title: 'Ajeno',
        body: 'Ajeno',
        reportId: null,
        readAt: null,
        createdAt: new Date(),
      },
    ]);

    await request(app)
      .patch(`/v1/notifications/${otherNotificationId}/read`)
      .set('Authorization', `Bearer ${session.token}`)
      .expect(404);
    await request(app)
      .patch('/v1/notifications/not-a-uuid/read')
      .set('Authorization', `Bearer ${session.token}`)
      .expect(422);
  });
});
