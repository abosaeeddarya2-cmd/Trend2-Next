-- Match the 10-minute visible-page Android scan budget and allow up to 60 seconds
-- for the final acknowledged batch to be persisted after the scanner's time budget ends.
DROP TRIGGER IF EXISTS scan_session_batch_budget_guard;

CREATE TRIGGER IF NOT EXISTS scan_session_batch_budget_guard
BEFORE INSERT ON scan_session_batches
BEGIN
  SELECT CASE WHEN
    NOT EXISTS (
      SELECT 1 FROM scan_session_batches existing
      WHERE existing.session_id = NEW.session_id
        AND existing.batch_id = NEW.batch_id
    )
    AND NOT EXISTS (
      SELECT 1 FROM scan_sessions session
      WHERE session.session_id = NEW.session_id
        AND session.device_id = NEW.device_id
        AND session.store_id = NEW.store_id
        AND session.page_url = NEW.page_url
        AND (julianday(NEW.created_at) - julianday(session.started_at)) * 86400 <= 660
        AND (julianday(NEW.created_at) - julianday(session.started_at)) * 86400 >= -5
    )
  THEN RAISE(ABORT, 'SCAN_SESSION_BUDGET_EXCEEDED_OR_CONFLICT') END;
END;
