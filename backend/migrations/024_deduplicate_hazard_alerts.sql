-- A municipal user receives at most one hazard alert per report.
-- Status changes keep their separate notification history.
CREATE UNIQUE INDEX notifications_hazard_recipient_report_idx
  ON notifications (user_id, report_id)
  WHERE type = 'hazard_report';
