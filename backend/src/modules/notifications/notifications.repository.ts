import type { PoolClient } from 'pg';
import { getPool } from '../../db/pool.js';
import type { ReportStatus } from '../reports/types.js';
import { hazardNotificationCopy, statusNotificationCopy } from './notifications.copy.js';

export type NotificationType = 'report_status' | 'hazard_report';

export interface NotificationItem {
  readonly id: string;
  readonly type: NotificationType;
  readonly title: string;
  readonly body: string;
  readonly reportId: string | null;
  readonly readAt: Date | null;
  readonly createdAt: Date;
}

export interface NotificationPage {
  readonly items: readonly NotificationItem[];
  readonly page: number;
  readonly pageSize: number;
  readonly total: number;
  readonly unreadCount: number;
}

export interface DeviceRegistrationInput {
  readonly fcmToken: string;
  readonly platform?: 'android';
}

export interface NotificationsRepository {
  registerDevice(userId: string, input: DeviceRegistrationInput): Promise<void>;
  deactivateDevice(userId: string, fcmToken: string): Promise<void>;
  list(userId: string, page: number, pageSize: number): Promise<NotificationPage>;
  markRead(userId: string, notificationId: string): Promise<boolean>;
  markAllRead(userId: string): Promise<number>;
  unreadCount(userId: string): Promise<number>;
}

export class PgNotificationsRepository implements NotificationsRepository {
  async registerDevice(userId: string, input: DeviceRegistrationInput): Promise<void> {
    await getPool().query(
      `INSERT INTO device_tokens (user_id, fcm_token, platform)
       VALUES ($1, $2, $3)
       ON CONFLICT (fcm_token) DO UPDATE
       SET user_id = EXCLUDED.user_id,
           platform = EXCLUDED.platform,
           is_active = true,
           last_seen_at = now()`,
      [userId, input.fcmToken, input.platform ?? 'android'],
    );
  }

  async deactivateDevice(userId: string, fcmToken: string): Promise<void> {
    await getPool().query(
      `UPDATE device_tokens SET is_active = false
       WHERE user_id = $1 AND fcm_token = $2`,
      [userId, fcmToken],
    );
  }

  async list(userId: string, page: number, pageSize: number): Promise<NotificationPage> {
    const pool = getPool();
    const [items, total, unread] = await Promise.all([
      pool.query<{
        id: string;
        type: NotificationType;
        title: string;
        body: string;
        report_id: string | null;
        read_at: Date | null;
        created_at: Date;
      }>(
        `SELECT id, type, title, body, report_id, read_at, created_at
         FROM notifications
         WHERE user_id = $1
         ORDER BY created_at DESC, id DESC
         LIMIT $2 OFFSET $3`,
        [userId, pageSize, (page - 1) * pageSize],
      ),
      pool.query<{ count: string }>(
        `SELECT count(*)::text AS count FROM notifications WHERE user_id = $1`,
        [userId],
      ),
      pool.query<{ count: string }>(
        `SELECT count(*)::text AS count FROM notifications
         WHERE user_id = $1 AND read_at IS NULL`,
        [userId],
      ),
    ]);

    return {
      items: items.rows.map((row) => ({
        id: row.id,
        type: row.type,
        title: row.title,
        body: row.body,
        reportId: row.report_id,
        readAt: row.read_at,
        createdAt: row.created_at,
      })),
      page,
      pageSize,
      total: Number(total.rows[0]?.count ?? 0),
      unreadCount: Number(unread.rows[0]?.count ?? 0),
    };
  }

  async markRead(userId: string, notificationId: string): Promise<boolean> {
    const result = await getPool().query(
      `UPDATE notifications SET read_at = now()
       WHERE user_id = $1 AND id = $2 AND read_at IS NULL`,
      [userId, notificationId],
    );
    return (result.rowCount ?? 0) > 0;
  }

  async markAllRead(userId: string): Promise<number> {
    const result = await getPool().query(
      `UPDATE notifications SET read_at = now()
       WHERE user_id = $1 AND read_at IS NULL`,
      [userId],
    );
    return result.rowCount ?? 0;
  }

  async unreadCount(userId: string): Promise<number> {
    const result = await getPool().query<{ count: string }>(
      `SELECT count(*)::text AS count FROM notifications
       WHERE user_id = $1 AND read_at IS NULL`,
      [userId],
    );
    return Number(result.rows[0]?.count ?? 0);
  }
}

export interface StatusNotificationInput {
  readonly userId: string;
  readonly reportId: string;
  readonly status: ReportStatus;
  readonly categoryLabel: string;
}

/**
 * Transactional enqueue: the notification and its outbox row are written with
 * the same connection that just updated the report status (§3 of plan/08).
 */
export async function enqueueStatusNotification(
  client: PoolClient,
  input: StatusNotificationInput,
): Promise<void> {
  const copy = statusNotificationCopy(input.status, input.categoryLabel);
  const data = JSON.stringify({
    type: 'report_status',
    reportId: input.reportId,
    status: input.status,
  });

  await client.query(
    `WITH inserted AS (
       INSERT INTO notifications (user_id, report_id, type, title, body, data)
       VALUES ($1, $2, 'report_status', $3, $4, $5::jsonb)
       RETURNING id
     )
     INSERT INTO notification_outbox (notification_id)
     SELECT id FROM inserted`,
    [input.userId, input.reportId, copy.title, copy.body, data],
  );
}

export interface HazardNotificationInput {
  readonly reportId: string;
  readonly categoryLabel: string;
}

/**
 * Alert active staff who are responsible for the report. The same transaction
 * saves each recipient's inbox item and schedules its push delivery.
 */
export async function enqueueHazardNotification(
  client: PoolClient,
  input: HazardNotificationInput,
): Promise<void> {
  const copy = hazardNotificationCopy(input.categoryLabel);
  const data = JSON.stringify({
    type: 'hazard_report',
    reportId: input.reportId,
  });

  await client.query(
    `WITH inserted AS (
       INSERT INTO notifications (user_id, report_id, type, title, body, data)
       SELECT u.id, $1, 'hazard_report', $2, $3, $4::jsonb
       FROM users u
       JOIN reports r ON r.id = $1
       WHERE u.role IN ('municipal', 'admin')
         AND u.is_active
         AND u.deleted_at IS NULL
         AND (
           u.municipal_district_code IS NULL OR EXISTS (
             SELECT 1 FROM municipal_districts d
             WHERE d.code = u.municipal_district_code
               AND ST_Intersects(d.boundary, r.footprint::geometry)
           )
         )
       ON CONFLICT (user_id, report_id) WHERE type = 'hazard_report' DO NOTHING
       RETURNING id
     )
     INSERT INTO notification_outbox (notification_id)
     SELECT id FROM inserted`,
    [input.reportId, copy.title, copy.body, data],
  );
}
