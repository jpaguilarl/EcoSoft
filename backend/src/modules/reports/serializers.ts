import type { PriorityConfig } from '../priority/priority.config.js';
import { priorityReference } from '../priority/priority.config.js';
import type { CategoryRecord, HistoryRecord, ReportRecord, StreamRecord } from './types.js';

/** API shapes (§4.1, §4.5). camelCase, dates as ISO-8601 UTC. */

export interface StreamResponse {
  readonly code: string;
  readonly name: string;
  readonly color: string;
  readonly colorToken: string;
  readonly description: string;
  readonly examples: readonly string[];
}

export interface CategoryStreamResponse {
  readonly code: string;
  readonly name: string;
  readonly color: string;
  readonly colorToken: string;
}

export interface CategoryResponse {
  readonly id: number;
  readonly slug: string;
  readonly name: string;
  readonly description: string;
  readonly examples: readonly string[];
  readonly stream: CategoryStreamResponse;
  readonly iconKey: string;
  readonly defaultSeverity: number;
  readonly typeWeight: number;
  readonly referencePriority: 'alta' | 'media' | 'baja';
  readonly handlingNote: string | null;
}

export interface CategorySummaryResponse {
  readonly id: number;
  readonly slug: string;
  readonly name: string;
  readonly iconKey: string;
  readonly stream: CategoryStreamResponse;
}

export interface ReportViewer {
  readonly userId: string;
  readonly isMunicipal: boolean;
}

export function serializeStream(stream: StreamRecord): StreamResponse {
  return {
    code: stream.code,
    name: stream.name,
    color: stream.color,
    colorToken: stream.colorToken,
    description: stream.description,
    examples: stream.examples,
  };
}

export function serializeCategory(
  category: CategoryRecord,
  config: PriorityConfig,
): CategoryResponse {
  return {
    id: category.id,
    slug: category.slug,
    name: category.name,
    description: category.description,
    examples: category.examples,
    stream: {
      code: category.stream.code,
      name: category.stream.name,
      color: category.stream.color,
      colorToken: category.stream.colorToken,
    },
    iconKey: category.iconKey,
    defaultSeverity: category.defaultSeverity,
    typeWeight: category.typeWeight,
    referencePriority: priorityReference(category.typeWeight, config),
    handlingNote: category.handlingNote,
  };
}

export function serializeCategorySummary(category: CategoryRecord): CategorySummaryResponse {
  return {
    id: category.id,
    slug: category.slug,
    name: category.name,
    iconKey: category.iconKey,
    stream: {
      code: category.stream.code,
      name: category.stream.name,
      color: category.stream.color,
      colorToken: category.stream.colorToken,
    },
  };
}

export function mediaUrl(key: string): string {
  return `/v1/media/${key}`;
}

function serializePriority(report: ReportRecord) {
  return {
    score: report.priorityScore,
    level: report.priorityLevel,
    breakdown: report.priorityBreakdown,
    appliedFloor: report.priorityBreakdown.appliedFloor === true,
  };
}

export interface NearestZoneResponse {
  readonly id: string;
  readonly name: string;
  readonly type: string;
  readonly distanceToEdgeM: number | null;
}

function serializeNearestZone(report: ReportRecord): NearestZoneResponse | null {
  const proximity = report.priorityBreakdown.proximity;
  if (proximity.zoneId === undefined) return null;
  return {
    id: proximity.zoneId,
    name: proximity.zoneName ?? '',
    type: proximity.zoneType ?? '',
    distanceToEdgeM: proximity.distanceM ?? report.distanceToNearestZoneM,
  };
}

function serializeRecurrence(report: ReportRecord, config: PriorityConfig) {
  return {
    clusterId: report.cluster?.id ?? null,
    activeCount: Math.max(0, (report.priorityBreakdown.frequency?.activeReports ?? 1) - 1),
    windowDays: config.windowDays,
  };
}

export interface ReportSummaryResponse {
  readonly id: string;
  readonly thumbUrl: string;
  readonly category: CategorySummaryResponse;
  readonly priority: ReturnType<typeof serializePriority>;
  readonly status: string;
  readonly location: {
    readonly latitude: number;
    readonly longitude: number;
    readonly accuracyM: number | null;
    readonly extentEnd?: { readonly latitude: number; readonly longitude: number };
  };
  readonly capturedAt: string;
  readonly recurrence: ReturnType<typeof serializeRecurrence>;
  readonly distanceToNearestZoneM: number | null;
  readonly nearestZone: NearestZoneResponse | null;
}

export function serializeReportSummary(
  report: ReportRecord,
  config: PriorityConfig,
): ReportSummaryResponse {
  return {
    id: report.id,
    thumbUrl: mediaUrl(report.thumbKey),
    category: serializeCategorySummary(report.category),
    priority: serializePriority(report),
    status: report.status,
    location: {
      latitude: report.latitude,
      longitude: report.longitude,
      accuracyM: report.accuracyM,
      ...(report.extentEnd === undefined ? {} : { extentEnd: report.extentEnd }),
    },
    capturedAt: report.capturedAt.toISOString(),
    recurrence: serializeRecurrence(report, config),
    distanceToNearestZoneM: report.distanceToNearestZoneM,
    nearestZone: serializeNearestZone(report),
  };
}

export interface ReportDetailResponse extends Omit<ReportSummaryResponse, 'thumbUrl'> {
  readonly canEditCategory: boolean;
  readonly clientUuid: string;
  readonly imageUrl: string;
  readonly thumbUrl: string;
  readonly severity: number;
  readonly aiLabels: readonly { readonly text: string; readonly confidence: number }[];
  readonly aiSuggested: boolean;
  readonly notes?: string;
  readonly cluster: {
    readonly id: string;
    readonly centroid: { readonly latitude: number; readonly longitude: number };
    readonly radiusM: number;
    readonly reportCount: number;
    readonly activeCount: number;
    readonly firstSeenAt: string;
    readonly lastSeenAt: string;
  } | null;
  readonly createdAt: string;
  readonly updatedAt: string;
  readonly resolvedAt: string | null;
}

export function serializeReportDetail(
  report: ReportRecord,
  viewer: ReportViewer,
  config: PriorityConfig,
): ReportDetailResponse {
  const canSeeNotes = viewer.isMunicipal || viewer.userId === report.userId;
  const base: ReportDetailResponse = {
    canEditCategory:
      !viewer.isMunicipal && viewer.userId === report.userId && report.status === 'pendiente',
    id: report.id,
    clientUuid: report.clientUuid,
    category: serializeCategorySummary(report.category),
    imageUrl: mediaUrl(report.imageKey),
    thumbUrl: mediaUrl(report.thumbKey),
    location: {
      latitude: report.latitude,
      longitude: report.longitude,
      accuracyM: report.accuracyM,
      ...(report.extentEnd === undefined ? {} : { extentEnd: report.extentEnd }),
    },
    capturedAt: report.capturedAt.toISOString(),
    severity: report.severity,
    status: report.status,
    priority: serializePriority(report),
    recurrence: serializeRecurrence(report, config),
    distanceToNearestZoneM: report.distanceToNearestZoneM,
    nearestZone: serializeNearestZone(report),
    aiLabels: report.aiLabels,
    aiSuggested: report.aiSuggested,
    cluster:
      report.cluster === null
        ? null
        : {
            id: report.cluster.id,
            centroid: report.cluster.centroid,
            radiusM: report.cluster.radiusM,
            reportCount: report.cluster.reportCount,
            activeCount: report.cluster.activeCount,
            firstSeenAt: report.cluster.firstSeenAt.toISOString(),
            lastSeenAt: report.cluster.lastSeenAt.toISOString(),
          },
    createdAt: report.createdAt.toISOString(),
    updatedAt: report.updatedAt.toISOString(),
    resolvedAt: report.resolvedAt?.toISOString() ?? null,
  };
  return canSeeNotes && report.notes !== null ? { ...base, notes: report.notes } : base;
}

export interface HistoryEntryResponse {
  readonly id: string;
  readonly fromStatus: string | null;
  readonly toStatus: string;
  readonly changedBy: string;
  readonly note: string | null;
  readonly categoryChange?: HistoryRecord['categoryChange'];
  readonly createdAt: string;
}

export function serializeHistoryEntry(entry: HistoryRecord): HistoryEntryResponse {
  return {
    id: entry.id,
    fromStatus: entry.fromStatus,
    toStatus: entry.toStatus,
    changedBy: entry.changedBy,
    note: entry.note,
    ...(entry.categoryChange === undefined ? {} : { categoryChange: entry.categoryChange }),
    createdAt: entry.createdAt.toISOString(),
  };
}
