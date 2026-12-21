CREATE TABLE IF NOT EXISTS scan_sessions (
  session_id TEXT PRIMARY KEY,
  device_id TEXT NOT NULL,
  store_id TEXT NOT NULL,
  page_url TEXT NOT NULL,
  product_count INTEGER NOT NULL DEFAULT 0 CHECK(product_count BETWEEN 0 AND 100),
  batch_count INTEGER NOT NULL DEFAULT 0 CHECK(batch_count BETWEEN 0 AND 10),
  started_at TEXT NOT NULL,
  updated_at TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS scan_session_batches (
  session_id TEXT NOT NULL REFERENCES scan_sessions(session_id) ON DELETE CASCADE,
  batch_id TEXT NOT NULL,
  device_id TEXT NOT NULL,
  store_id TEXT NOT NULL,
  page_url TEXT NOT NULL,
  product_count INTEGER NOT NULL CHECK(product_count BETWEEN 1 AND 10),
  payload_hash TEXT NOT NULL DEFAULT '',
  state TEXT NOT NULL DEFAULT 'reserved' CHECK(state IN ('reserved','completed')),
  created_at TEXT NOT NULL,
  PRIMARY KEY(session_id, batch_id)
);

CREATE INDEX IF NOT EXISTS idx_scan_sessions_device_updated
  ON scan_sessions(device_id, updated_at DESC);
CREATE INDEX IF NOT EXISTS idx_scan_sessions_started
  ON scan_sessions(started_at);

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
        AND session.product_count + NEW.product_count <= 100
        AND session.batch_count < 10
        AND (julianday(NEW.created_at) - julianday(session.started_at)) * 86400 <= 180
        AND (julianday(NEW.created_at) - julianday(session.started_at)) * 86400 >= -5
    )
  THEN RAISE(ABORT, 'SCAN_SESSION_BUDGET_EXCEEDED_OR_CONFLICT') END;
END;

CREATE TRIGGER IF NOT EXISTS scan_session_batch_budget_count
AFTER INSERT ON scan_session_batches
BEGIN
  UPDATE scan_sessions
  SET product_count = product_count + NEW.product_count,
      batch_count = batch_count + 1,
      updated_at = NEW.created_at
  WHERE session_id = NEW.session_id;
END;
