import type { Logger } from '../../lib/logger.js';
import { AppError } from '../../lib/http-error.js';
import type { PriorityService } from '../priority/priority.service.js';
import type { CatalogRepository } from '../catalog/catalog.repository.js';
import { PgCatalogRepository } from '../catalog/catalog.repository.js';
import type { ReportsRepository, ReportsTransaction } from './reports.repository.js';
import { PgReportsRepository } from './reports.repository.js';
import type { StorageService } from './storage.service.js';
import { MAX_UPLOAD_BYTES } from './storage.service.js';
import { assertRealImage, sanitizeImage } from './image.service.js';
import { assertOwnedImageKey, thumbKeyFor } from './media-key.js';
import type { AiLabel, Coordinates, HistoryRecord, ReportRecord, ReportStatus } from './types.js';

/**
 * Reports application service (D3).
 *
 * Creation is transactional: validate → sanitize image → assign cluster →
 * insert → compute priority → initial history → recompute peers. Peer
 * recomputation is synchronous (≤100 rows) on purpose: RF-10b consistency is
 * worth a few milliseconds and avoids the UI showing a stale frequency next to
 * a fresh report. The zone path is asynchronous (priority_jobs) because it can
 * touch many reports.
 */

export interface CreateReportInput {
  readonly clientUuid: string;
  readonly categoryId: number;
  readonly imageKey: string;
  readonly latitude: number;
  readonly longitude: number;
  readonly accuracyM?: number;
  readonly extentEnd?: Coordinates;
  readonly capturedAt: string;
  readonly severity: number;
  readonly notes?: string;
  readonly aiLabels?: readonly AiLabel[];
  readonly aiSuggested?: boolean;
}

export interface CreateReportResult {
  readonly report: ReportRecord;
  readonly created: boolean;
}

export interface ReportViewer {
  readonly userId: string;
  readonly isMunicipal: boolean;
}

export interface ChangeStatusInput {
  readonly status: ReportStatus;
  readonly expectedStatus?: ReportStatus;
  readonly note?: string;
}

export interface CorrectCategoryInput {
  readonly categoryId: number;
  readonly expectedCategoryId: number;
}

export interface ReportListQuery {
  readonly repoFilter: Parameters<ReportsRepository['list']>[0];
}

export interface ReportsService {
  create(userId: string, input: CreateReportInput): Promise<CreateReportResult>;
  list(query: ReportListQuery): Promise<Awaited<ReturnType<ReportsRepository['list']>>>;
  counts(
    filter: Parameters<ReportsRepository['counts']>[0],
  ): Promise<Awaited<ReturnType<ReportsRepository['counts']>>>;
  get(id: string): Promise<ReportRecord>;
  getHistory(id: string, viewer: ReportViewer): Promise<HistoryRecord[]>;
  correctCategory(
    id: string,
    userId: string,
    input: CorrectCategoryInput,
  ): Promise<{ report: ReportRecord; history: HistoryRecord[] }>;
  changeStatus(
    id: string,
    actorId: string,
    input: ChangeStatusInput,
  ): Promise<{ report: ReportRecord; history: HistoryRecord[] }>;
}

const MAX_AI_LABELS = 10;
const MAX_SEGMENT_M = 2_000;

function assertExtent(start: Coordinates, end: Coordinates): void {
  const radians = Math.PI / 180;
  const a =
    Math.sin(((end.latitude - start.latitude) * radians) / 2) ** 2 +
    Math.cos(start.latitude * radians) *
      Math.cos(end.latitude * radians) *
      Math.sin(((end.longitude - start.longitude) * radians) / 2) ** 2;
  const distanceM = 2 * 6_371_008.8 * Math.asin(Math.min(1, Math.sqrt(a)));
  if (distanceM < 5 || distanceM > MAX_SEGMENT_M) {
    throw new AppError('VALIDATION_ERROR', 'Marca un tramo de entre 5 m y 2 km.', {
      status: 422,
      errors: [{ path: 'extentEnd', message: 'Escoge un final a entre 5 m y 2 km del inicio.' }],
    });
  }
}
const FIVE_MINUTES_MS = 5 * 60 * 1000;

/** Allowed transitions and whether they require an explanatory note. */
export const TRANSITIONS: Readonly<
  Record<ReportStatus, ReadonlyArray<{ readonly to: ReportStatus; readonly note: boolean }>>
> = {
  pendiente: [{ to: 'en_atencion', note: false }],
  en_atencion: [
    { to: 'resuelto', note: false },
    { to: 'pendiente', note: true },
  ],
  resuelto: [{ to: 'en_atencion', note: true }],
};

function isUniqueViolation(error: unknown): boolean {
  return (
    typeof error === 'object' &&
    error !== null &&
    'code' in error &&
    (error as { code?: unknown }).code === '23505'
  );
}

export function assertTransition(
  from: ReportStatus,
  to: ReportStatus,
  note: string | undefined,
): void {
  const allowed = TRANSITIONS[from].find((transition) => transition.to === to);
  if (allowed === undefined) {
    throw new AppError('INVALID_TRANSITION', `The transition ${from} → ${to} is not allowed.`);
  }
  if (allowed.note && (note ?? '').trim() === '') {
    throw new AppError(
      'INVALID_TRANSITION',
      `The transition ${from} → ${to} requires a note of at most 280 characters.`,
    );
  }
}

export interface ReportsServiceDeps {
  readonly repository: ReportsRepository;
  readonly catalog: CatalogRepository;
  readonly storage: StorageService;
  readonly priority: PriorityService;
  readonly logger: Logger;
}

export class DefaultReportsService implements ReportsService {
  constructor(private readonly deps: ReportsServiceDeps) {}

  async create(userId: string, input: CreateReportInput): Promise<CreateReportResult> {
    const startedAt = Date.now();
    const existing = await this.deps.repository.findByClientUuid(userId, input.clientUuid);
    if (existing !== null) {
      return { report: existing, created: false };
    }

    assertOwnedImageKey(input.imageKey, userId);
    if (input.extentEnd !== undefined) assertExtent(input, input.extentEnd);

    const category = await this.deps.catalog.getCategoryById(input.categoryId);
    if (category === null) {
      throw new AppError('NOT_FOUND', 'The requested category does not exist.');
    }
    if (!category.isActive) {
      throw new AppError('CATEGORY_INACTIVE', 'The requested category is not active.');
    }

    const info = await this.deps.storage.head(input.imageKey);
    if (info === null) {
      throw new AppError('IMAGE_NOT_FOUND', 'The uploaded image does not exist.');
    }
    if (info.size > MAX_UPLOAD_BYTES) {
      throw new AppError('UPLOAD_TOO_LARGE', 'Images must be 8 MB or smaller.');
    }

    const original = await this.deps.storage.getBuffer(input.imageKey);
    if (original.byteLength > MAX_UPLOAD_BYTES) {
      throw new AppError('UPLOAD_TOO_LARGE', 'Images must be 8 MB or smaller.');
    }
    assertRealImage(original);

    const thumbKey = thumbKeyFor(input.imageKey);
    let sanitized;
    try {
      sanitized = await sanitizeImage(original);
    } catch (error) {
      await this.deps.storage.remove(input.imageKey).catch(() => undefined);
      throw error;
    }

    try {
      await this.deps.storage.put(input.imageKey, sanitized.buffer, 'image/jpeg');
      await this.deps.storage.put(thumbKey, sanitized.thumbBuffer, 'image/jpeg');
    } catch (error) {
      await Promise.all([
        this.deps.storage.remove(input.imageKey).catch(() => undefined),
        this.deps.storage.remove(thumbKey).catch(() => undefined),
      ]);
      throw error;
    }

    const capturedAt = new Date(input.capturedAt);
    const aiLabels = (input.aiLabels ?? []).slice(0, MAX_AI_LABELS);

    try {
      const report = await this.deps.repository.withTransaction(async (tx) => {
        const priorityCategory = await tx.getCategoryForPriority(input.categoryId);
        if (priorityCategory === null) {
          throw new AppError('NOT_FOUND', 'The requested category does not exist.');
        }
        if (!priorityCategory.isActive) {
          throw new AppError('CATEGORY_INACTIVE', 'The requested category is not active.');
        }

        await tx.lockCell(input.latitude, input.longitude);
        const clusterId =
          (await tx.findCluster(input.latitude, input.longitude)) ??
          (await tx.createCluster(input.latitude, input.longitude));

        const reportId = await tx.insertReport({
          userId,
          clientUuid: input.clientUuid,
          categoryId: input.categoryId,
          imageKey: input.imageKey,
          thumbKey,
          imageWidth: sanitized.width,
          imageHeight: sanitized.height,
          imageBytes: sanitized.bytes,
          latitude: input.latitude,
          longitude: input.longitude,
          ...(input.extentEnd === undefined ? {} : { extentEnd: input.extentEnd }),
          accuracyM: input.accuracyM ?? null,
          capturedAt,
          severity: input.severity,
          notes: input.notes ?? null,
          aiLabels,
          aiSuggested: input.aiSuggested ?? false,
          clusterId,
        });

        await tx.insertHistory({
          reportId,
          fromStatus: null,
          toStatus: 'pendiente',
          changedBy: userId,
          note: null,
        });

        await tx.recompute(reportId);
        await tx.refreshCluster(clusterId, true);

        const peers = await (tx.nearbyIds?.(reportId) ?? tx.peerIds(clusterId, reportId, 100));
        for (const peerId of peers) {
          await tx.recompute(peerId);
        }

        const created = await tx.getReport(reportId);
        if (created === null) {
          throw new Error('report disappeared after insert');
        }

        if (priorityCategory.stream === 'peligroso') {
          await tx.enqueueHazardNotification({
            reportId,
            categoryLabel: category.name,
          });
        }

        return created;
      });

      this.deps.logger.info(
        {
          reportId: report.id,
          categoryId: report.category.id,
          severity: report.severity,
          priorityLevel: report.priorityLevel,
          appliedFloor: report.priorityBreakdown.appliedFloor === true,
          durationMs: Date.now() - startedAt,
        },
        'report created',
      );

      return { report, created: true };
    } catch (error) {
      if (isUniqueViolation(error)) {
        const raced = await this.deps.repository.findByClientUuid(userId, input.clientUuid);
        if (raced !== null) {
          return { report: raced, created: false };
        }
      }
      throw error;
    }
  }

  async list(query: ReportListQuery): Promise<Awaited<ReturnType<ReportsRepository['list']>>> {
    return this.deps.repository.list(query.repoFilter);
  }

  async counts(
    filter: Parameters<ReportsRepository['counts']>[0],
  ): Promise<Awaited<ReturnType<ReportsRepository['counts']>>> {
    return this.deps.repository.counts(filter);
  }

  async get(id: string): Promise<ReportRecord> {
    const report = await this.deps.repository.findById(id);
    if (report === null) {
      throw new AppError('NOT_FOUND', 'The requested report does not exist.');
    }
    return report;
  }

  async getHistory(id: string, viewer: ReportViewer): Promise<HistoryRecord[]> {
    const report = await this.get(id);
    if (!viewer.isMunicipal && viewer.userId !== report.userId) {
      throw new AppError('FORBIDDEN', 'Only the owner or a municipal entity can read the history.');
    }
    return this.deps.repository.getHistory(id);
  }

  async correctCategory(
    id: string,
    userId: string,
    input: CorrectCategoryInput,
  ): Promise<{ report: ReportRecord; history: HistoryRecord[] }> {
    return this.deps.repository.withTransaction(async (tx) => {
      if (!(await tx.lockReport(id))) {
        throw new AppError('NOT_FOUND', 'El reporte ya no está disponible.');
      }
      const before = await tx.getReport(id);
      if (before === null) throw new AppError('NOT_FOUND', 'El reporte ya no está disponible.');
      if (before.userId !== userId) {
        throw new AppError('FORBIDDEN', 'Solo quien envió el reporte puede corregir su categoría.');
      }
      if (before.status !== 'pendiente') {
        throw new AppError('STATUS_CONFLICT', 'Solo se pueden corregir reportes pendientes.');
      }
      if (before.category.id === input.categoryId) {
        return { report: before, history: await tx.getHistory(id) };
      }
      if (before.category.id !== input.expectedCategoryId) {
        throw new AppError(
          'CATEGORY_CONFLICT',
          'La categoría cambió. Revisa el reporte e inténtalo de nuevo.',
        );
      }
      const category = await tx.getCategoryForPriority(input.categoryId);
      if (category === null) throw new AppError('NOT_FOUND', 'La categoría no existe.');
      if (!category.isActive)
        throw new AppError('CATEGORY_INACTIVE', 'La categoría no está disponible.');

      await tx.updateCategory(id, category.id);
      await tx.recompute(id);
      const report = await tx.getReport(id);
      if (report === null) throw new Error('report disappeared after category correction');

      await tx.insertHistory({
        reportId: id,
        fromStatus: 'pendiente',
        toStatus: 'pendiente',
        changedBy: userId,
        note: 'El ciudadano corrigió el tipo de residuo.',
        categoryChange: {
          previousCategory: { id: before.category.id, name: before.category.name },
          newCategory: { id: report.category.id, name: report.category.name },
          previousPriorityScore: before.priorityScore,
          newPriorityScore: report.priorityScore,
        },
      });
      if (category.stream === 'peligroso' && before.category.stream.code !== 'peligroso') {
        await tx.enqueueHazardNotification({ reportId: id, categoryLabel: report.category.name });
      }
      return { report, history: await tx.getHistory(id) };
    });
  }

  async changeStatus(
    id: string,
    actorId: string,
    input: ChangeStatusInput,
  ): Promise<{ report: ReportRecord; history: HistoryRecord[] }> {
    const startedAt = Date.now();

    const outcome = await this.deps.repository.withTransaction(async (tx) => {
      const locked = await tx.lockReport(id);
      if (!locked) {
        throw new AppError('NOT_FOUND', 'The requested report does not exist.');
      }

      const before = await tx.getReport(id);
      if (before === null) {
        throw new AppError('NOT_FOUND', 'The requested report does not exist.');
      }

      if (input.expectedStatus !== undefined && before.status !== input.expectedStatus) {
        throw new AppError(
          'STATUS_CONFLICT',
          `The report is currently ${before.status}; expected ${input.expectedStatus}.`,
        );
      }

      assertTransition(before.status, input.status, input.note);

      const resolvedAt = input.status === 'resuelto' ? new Date() : null;
      await tx.updateStatus(id, input.status, resolvedAt);

      await tx.insertHistory({
        reportId: id,
        fromStatus: before.status,
        toStatus: input.status,
        changedBy: actorId,
        note: input.note ?? null,
      });

      // D8: the aviso lives in the same transaction as the status change, so
      // the citizen sees it in the inbox even if FCM is down afterwards.
      await tx.enqueueStatusNotification({
        userId: before.userId,
        reportId: id,
        status: input.status,
        categoryLabel: before.category.name,
      });

      if (before.cluster !== null) {
        await tx.refreshCluster(before.cluster.id, false);
      }
      await tx.recompute(id);

      const report = await tx.getReport(id);
      if (report === null) {
        throw new AppError('NOT_FOUND', 'The requested report does not exist.');
      }
      return { report, history: await tx.getHistory(id) };
    });

    this.deps.logger.info(
      {
        reportId: id,
        reportStatus: outcome.report.status,
        historyCount: outcome.history.length,
        durationMs: Date.now() - startedAt,
      },
      'report status changed',
    );

    return outcome;
  }
}

export interface ReportsServiceFactoryDeps {
  readonly repository?: ReportsRepository;
  readonly catalog?: CatalogRepository;
  readonly storage: StorageService;
  readonly priority: PriorityService;
  readonly logger: Logger;
}

export function createReportsService(deps: ReportsServiceFactoryDeps): ReportsService {
  const repository = deps.repository ?? new PgReportsRepository(deps.priority);
  const catalog = deps.catalog ?? new PgCatalogRepository();
  return new DefaultReportsService({
    repository,
    catalog,
    storage: deps.storage,
    priority: deps.priority,
    logger: deps.logger,
  });
}

/** Input validation shared by routes and tests. */
export function assertCapturedAt(capturedAt: string): void {
  const value = Date.parse(capturedAt);
  if (!Number.isFinite(value)) {
    throw new AppError('VALIDATION_ERROR', 'capturedAt must be an ISO-8601 timestamp.', {
      status: 422,
    });
  }
  const now = Date.now();
  if (value > now + FIVE_MINUTES_MS) {
    throw new AppError(
      'VALIDATION_ERROR',
      'capturedAt cannot be more than 5 minutes in the future.',
      { status: 422 },
    );
  }
  if (value < now - 30 * 24 * 60 * 60 * 1000) {
    throw new AppError('VALIDATION_ERROR', 'capturedAt cannot be older than 30 days.', {
      status: 422,
    });
  }
}

export type { ReportsTransaction };
