-- 014_hazard_notifications.sql
-- Municipal alert for hazardous-residue reports. The in-app inbox accepts the
-- new `hazard_report` type alongside citizen status avisos; both keep sharing
-- the notification_outbox (push delivery remains best-effort).
--
-- Immutable migration: never edit after it has been applied in an environment.

ALTER TABLE notifications
  DROP CONSTRAINT notifications_type_check;

ALTER TABLE notifications
  ADD CONSTRAINT notifications_type_check
  CHECK (type IN ('report_status', 'hazard_report'));

COMMENT ON COLUMN notifications.type IS
  'report_status: citizen status aviso; hazard_report: municipal hazardous-residue alert.';
