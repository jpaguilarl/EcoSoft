import type { Logger } from '../../lib/logger.js';

/**
 * Transport seam for FCM HTTP v1. Production uses `firebase-admin`; hermetic
 * tests inject fakes that record messages or simulate error codes.
 */
export interface FcmMessage {
  readonly token: string;
  readonly title: string;
  readonly body: string;
  readonly data: Readonly<Record<string, string>>;
  readonly channelId: string;
  readonly clickAction: string;
  /** Deep link opened by the system notification when the app is backgrounded. */
  readonly link?: string;
}

export interface FcmSendResult {
  readonly ok: boolean;
  /** Stable code: `UNREGISTERED`, `INVALID_ARGUMENT`, `SENDER_ID_MISMATCH`, `AUTH`, `RETRYABLE`. */
  readonly code?: string;
  readonly message?: string;
}

export interface FcmSender {
  send(message: FcmMessage): Promise<FcmSendResult>;
}

/** Codes that mean the token will never work again and must be deactivated. */
export const PERMANENT_TOKEN_CODES: ReadonlySet<string> = new Set([
  'UNREGISTERED',
  'INVALID_ARGUMENT',
  'SENDER_ID_MISMATCH',
]);

interface ServiceAccount {
  readonly project_id?: string;
  readonly client_email?: string;
  readonly private_key?: string;
}

function parseServiceAccount(json: string): ServiceAccount | null {
  if (json.trim() === '') return null;
  try {
    const parsed = JSON.parse(json) as ServiceAccount;
    if (
      typeof parsed.project_id !== 'string' ||
      typeof parsed.client_email !== 'string' ||
      typeof parsed.private_key !== 'string'
    ) {
      return null;
    }
    return parsed;
  } catch {
    return null;
  }
}

function mapMessagingError(error: unknown): FcmSendResult {
  const code = (error as { errorInfo?: { code?: string } })?.errorInfo?.code ?? '';
  const message = error instanceof Error ? error.message : String(error);
  switch (code) {
    case 'messaging/registration-token-not-registered':
      return { ok: false, code: 'UNREGISTERED', message };
    case 'messaging/invalid-argument':
      return { ok: false, code: 'INVALID_ARGUMENT', message };
    case 'messaging/sender-id-mismatch':
      return { ok: false, code: 'SENDER_ID_MISMATCH', message };
    case 'messaging/authentication-error':
    case 'messaging/third-party-auth-error':
      return { ok: false, code: 'AUTH', message };
    default:
      // Timeouts, 5xx, quota and unknown transport failures are retryable.
      return { ok: false, code: 'RETRYABLE', message };
  }
}

/**
 * Builds the production sender. Returns `null` (push disabled) when the
 * service-account JSON is absent or unreadable, so the outbox worker can
 * drain as `failed('push_disabled')` instead of crashing the process.
 */
export function createFirebaseSender(
  serviceAccountJson: string,
  logger?: Logger,
): FcmSender | null {
  const serviceAccount = parseServiceAccount(serviceAccountJson);
  if (serviceAccount === null) return null;
  // parseServiceAccount validated the three fields.
  const credentials = {
    projectId: serviceAccount.project_id as string,
    clientEmail: serviceAccount.client_email as string,
    privateKey: (serviceAccount.private_key as string).replace(/\\n/g, '\n'),
  };

  let messaging: Promise<{
    send: (message: unknown) => Promise<string>;
  }> | null = null;

  const loadMessaging = (): Promise<{ send: (message: unknown) => Promise<string> }> => {
    messaging ??= (async () => {
      const appModule = await import('firebase-admin/app');
      const messagingModule = await import('firebase-admin/messaging');
      appModule.initializeApp({
        credential: appModule.cert(credentials),
      });
      return messagingModule.getMessaging() as unknown as {
        send: (message: unknown) => Promise<string>;
      };
    })();
    return messaging;
  };

  return {
    async send(message: FcmMessage): Promise<FcmSendResult> {
      try {
        const client = await loadMessaging();
        await client.send({
          token: message.token,
          data: { ...message.data, title: message.title, body: message.body },
          android: { priority: 'high' },
        });
        return { ok: true };
      } catch (error) {
        const mapped = mapMessagingError(error);
        logger?.warn({ code: mapped.code ?? 'UNKNOWN' }, 'fcm send failed');
        return mapped;
      }
    },
  };
}
