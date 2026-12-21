-- Remove the per-session 100-product / 10-batch ceilings.
-- Keep per-request batches bounded to 10 products and each session bound to 180 seconds.
DROP TRIGGER IF EXISTS scan_session_batch_budget_guard;
DROP TRIGGER IF EXISTS scan_session_batch_budget_count;
DROP INDEX IF EXISTS idx_scan_sessions_device_updated;
DROP INDEX IF EXISTS idx_scan_sessions_started;

-- Rebuild the parent/child tables so existing installations lose the old CHECK constraints.
-- Rename the child first so its foreign key follows the legacy parent during the parent rename.
ALTER TABLE scan_session_batches RENAME TO scan_session_batches_legacy;
ALTER TABLE scan_sessions RENAME TO scan_sessions_legacy;

CREATE TABLE scan_sessions (
  session_id TEXT PRIMARY KEY,
  device_id TEXT NOT NULL,
  store_id TEXT NOT NULL,
  page_url TEXT NOT NULL,
  product_count INTEGER NOT NULL DEFAULT 0 CHECK(product_count >= 0),
  batch_count INTEGER NOT NULL DEFAULT 0 CHECK(batch_count >= 0),
  started_at TEXT NOT NULL,
  updated_at TEXT NOT NULL
);

CREATE TABLE scan_session_batches (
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

INSERT INTO scan_sessions(session_id,device_id,store_id,page_url,product_count,batch_count,started_at,updated_at)
SELECT session_id,device_id,store_id,page_url,product_count,batch_count,started_at,updated_at
FROM scan_sessions_legacy;

INSERT INTO scan_session_batches(session_id,batch_id,device_id,store_id,page_url,product_count,payload_hash,state,created_at)
SELECT session_id,batch_id,device_id,store_id,page_url,product_count,payload_hash,state,created_at
FROM scan_session_batches_legacy;

DROP TABLE scan_session_batches_legacy;
DROP TABLE scan_sessions_legacy;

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
