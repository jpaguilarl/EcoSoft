import { z } from 'zod';
import { problem500, problemContent, registry } from '../openapi/registry.js';

/**
 * OpenAPI schemas and paths for D8 notifications (device tokens, in-app inbox
 * and unread count). The same Zod objects validate requests in the router.
 */

export const DeviceRegistrationRequestSchema = registry.register(
  'DeviceRegistrationRequest',
  z.object({
    fcmToken: z.string().min(10).max(4096).openapi({ example: 'fcm-token-...' }),
    platform: z.enum(['android']).default('android'),
  }),
);

export const NotificationItemSchema = registry.register(
  'NotificationItem',
  z.object({
    id: z.uuid(),
    type: z.enum(['report_status', 'hazard_report']),
    title: z.string(),
    body: z.string(),
    reportId: z.uuid().nullable(),
    readAt: z.string().datetime({ offset: true }).nullable(),
    createdAt: z.string().datetime({ offset: true }),
  }),
);

export const NotificationPageSchema = registry.register(
  'NotificationPage',
  z.object({
    items: z.array(NotificationItemSchema),
    page: z.number().int().min(1),
    pageSize: z.number().int().min(1).max(100),
    total: z.number().int().min(0),
    unreadCount: z.number().int().min(0),
  }),
);

export const UnreadCountSchema = registry.register(
  'UnreadCount',
  z.object({ count: z.number().int().min(0) }),
);

const jsonBody = (schema: z.ZodType) => ({
  required: true,
  content: { 'application/json': { schema } },
});

const problem = (description: string) => ({ description, content: problemContent });

const unauthorized = problem('Missing, malformed or expired bearer token (`UNAUTHORIZED`).');

const validation = problem('Validation error (`VALIDATION_ERROR`, 422).');

const noContent = {
  description: 'Done. The response has no body.',
};

registry.registerPath({
  method: 'post',
  path: '/v1/devices',
  tags: ['notifications'],
  summary: 'Register an FCM device token (any authenticated user)',
  description:
    'Idempotent upsert by token. A token that belonged to another user is reassigned to the caller (shared device). Call again when Firebase rotates the token.',
  security: [{ bearerAuth: [] }],
  request: { body: jsonBody(DeviceRegistrationRequestSchema) },
  responses: {
    204: noContent,
    401: unauthorized,
    422: validation,
    500: problem500,
  },
});

registry.registerPath({
  method: 'delete',
  path: '/v1/devices/{token}',
  tags: ['notifications'],
  summary: 'Deactivate a device token on logout',
  description: 'Marks the token inactive. Idempotent: repeating the call still answers 204.',
  security: [{ bearerAuth: [] }],
  request: {
    params: z.object({ token: z.string().min(10).max(4096) }),
  },
  responses: {
    204: noContent,
    401: unauthorized,
    422: validation,
    500: problem500,
  },
});

registry.registerPath({
  method: 'get',
  path: '/v1/notifications',
  tags: ['notifications'],
  summary: 'List the caller notifications (newest first)',
  description:
    'Returns the in-app inbox with the unread count for the badge. Only the owner sees their notifications.',
  security: [{ bearerAuth: [] }],
  request: {
    query: z.object({
      page: z.coerce.number().int().min(1).default(1),
      pageSize: z.coerce.number().int().min(1).max(100).default(20),
    }),
  },
  responses: {
    200: {
      description: 'Notification page.',
      content: { 'application/json': { schema: NotificationPageSchema } },
    },
    401: unauthorized,
    422: validation,
    500: problem500,
  },
});

registry.registerPath({
  method: 'patch',
  path: '/v1/notifications/{id}/read',
  tags: ['notifications'],
  summary: 'Mark one notification as read',
  description:
    'Idempotent: an already-read notification still answers 204. Another user’s notification answers 404.',
  security: [{ bearerAuth: [] }],
  request: {
    params: z.object({ id: z.uuid() }),
  },
  responses: {
    204: noContent,
    401: unauthorized,
    404: problem('Notification not found for this user (`NOT_FOUND`).'),
    422: validation,
    500: problem500,
  },
});

registry.registerPath({
  method: 'post',
  path: '/v1/notifications/read-all',
  tags: ['notifications'],
  summary: 'Mark every notification as read',
  security: [{ bearerAuth: [] }],
  responses: {
    204: noContent,
    401: unauthorized,
    500: problem500,
  },
});

registry.registerPath({
  method: 'get',
  path: '/v1/notifications/unread-count',
  tags: ['notifications'],
  summary: 'Unread count for the bell badge',
  security: [{ bearerAuth: [] }],
  responses: {
    200: {
      description: 'Current unread count.',
      content: { 'application/json': { schema: UnreadCountSchema } },
    },
    401: unauthorized,
    500: problem500,
  },
});
