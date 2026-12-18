import type { ReportStatus } from '../reports/types.js';

export interface StatusNotificationCopy {
  readonly title: string;
  readonly body: string;
}

/**
 * Alert for municipal staff when a hazardous stream report is created. The
 * copy never includes coordinates, addresses or the reporting citizen.
 */
export function hazardNotificationCopy(categoryLabel: string): StatusNotificationCopy {
  return {
    title: 'Alerta de residuo peligroso',
    body: `Nuevo reporte de ${categoryLabel}. Revisa la bandeja municipal.`,
  };
}

/**
 * Civic copy for status notifications. Never includes coordinates, exact
 * addresses or the acting municipal account (§5 of plan/08).
 */
export function statusNotificationCopy(
  status: ReportStatus,
  categoryLabel: string,
): StatusNotificationCopy {
  switch (status) {
    case 'en_atencion':
      return {
        title: 'Tu reporte está en atención',
        body: `Tu reporte de ${categoryLabel} pasó a En atención.`,
      };
    case 'resuelto':
      return {
        title: 'Tu reporte fue resuelto',
        body: `Gracias por reportar. El punto de ${categoryLabel} fue atendido.`,
      };
    case 'pendiente':
      return {
        title: 'Tu reporte volvió a pendiente',
        body: `Tu reporte de ${categoryLabel} está nuevamente pendiente de atención.`,
      };
  }
}
