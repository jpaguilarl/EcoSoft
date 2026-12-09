import type { Server } from 'node:http';
import { createApp } from './app.js';
import { loadConfig } from './config/env.js';
import { closePool } from './db/pool.js';
import { createLogger } from './lib/logger.js';
import { startPriorityJobWorker } from './modules/priority/priority.jobs.js';
import { startNotificationJobWorker } from './modules/notifications/notifications.jobs.js';
import { provisionMunicipalAccount } from './modules/auth/municipal-provisioning.js';

const SHUTDOWN_TIMEOUT_MS = 10_000;

async function main(): Promise<void> {
  const config = loadConfig();
  const logger = createLogger(config);
  await provisionMunicipalAccount(process.env['MUNICIPAL_PROVISIONING'], logger);
  const app = createApp({ config, logger });

  const server: Server = app.listen(config.port, () => {
    logger.info(
      {
        port: config.port,
        env: config.nodeEnv,
        docs: `${config.publicBaseUrl}/docs`,
        openapi: `${config.publicBaseUrl}/openapi.json`,
      },
      'EcoSoft API listening',
    );
  });

  server.keepAliveTimeout = 65_000;
  server.headersTimeout = 66_000;

  // D3 priority queue worker: only here, never in createApp or tests.
  const worker = startPriorityJobWorker({ logger });
  // D8 FCM outbox worker: same lifecycle rules as the priority worker.
  const notificationsWorker = startNotificationJobWorker({ logger });

  server.on('error', (error: NodeJS.ErrnoException) => {
    worker.stop();
    notificationsWorker.stop();
    if (error.code === 'EADDRINUSE') {
      logger.fatal({ port: config.port }, 'port is already in use');
    } else {
      logger.fatal({ err: error }, 'HTTP server error');
    }
    void closePool().finally(() => {
      process.exit(1);
    });
  });

  let shuttingDown = false;

  const shutdown = async (signal: NodeJS.Signals): Promise<void> => {
    if (shuttingDown) {
      return;
    }
    shuttingDown = true;
    worker.stop();
    notificationsWorker.stop();
    logger.info({ signal }, 'graceful shutdown started');

    const forceExit = setTimeout(() => {
      logger.error({ timeoutMs: SHUTDOWN_TIMEOUT_MS }, 'graceful shutdown timed out, forcing exit');
      server.closeAllConnections();
      process.exit(1);
    }, SHUTDOWN_TIMEOUT_MS);
    forceExit.unref();

    server.close((closeError) => {
      clearTimeout(forceExit);
      if (closeError) {
        logger.error({ err: closeError }, 'HTTP server close failed');
      }
      void closePool()
        .then(() => {
          logger.info('graceful shutdown complete');
          process.exit(closeError ? 1 : 0);
        })
        .catch((poolError: unknown) => {
          logger.error({ err: poolError }, 'database pool close failed');
          process.exit(1);
        });
    });

    // Stop keep-alive sockets from delaying `server.close` indefinitely.
    server.closeIdleConnections();
  };

  process.once('SIGTERM', () => {
    void shutdown('SIGTERM');
  });
  process.once('SIGINT', () => {
    void shutdown('SIGINT');
  });
}

main().catch((error: unknown) => {
  process.stderr.write(`Failed to start EcoSoft API: ${String(error)}\n`);
  process.exit(1);
});
