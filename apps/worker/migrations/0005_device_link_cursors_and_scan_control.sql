CREATE TABLE IF NOT EXISTS device_link_cursors (
  device_id TEXT NOT NULL REFERENCES devices(device_id) ON DELETE CASCADE,
  store_id TEXT NOT NULL,
  last_link_id TEXT,
  cycle_count INTEGER NOT NULL DEFAULT 0 CHECK(cycle_count >= 0),
  updated_at TEXT NOT NULL,
  PRIMARY KEY(device_id, store_id)
);
CREATE INDEX IF NOT EXISTS idx_device_link_cursors_updated ON device_link_cursors(updated_at DESC);

CREATE TABLE IF NOT EXISTS device_scan_commands (
  command_id TEXT PRIMARY KEY,
  device_id TEXT NOT NULL REFERENCES devices(device_id) ON DELETE CASCADE,
  owner_telegram_id TEXT NOT NULL,
  store_id TEXT NOT NULL,
  action TEXT NOT NULL CHECK(action IN ('scan_start','scan_pause','scan_resume','scan_stop','link_next')),
  status TEXT NOT NULL CHECK(status IN ('pending','claimed','accepted','completed','rejected','failed','expired')),
  created_at TEXT NOT NULL, expires_at TEXT NOT NULL, claimed_at TEXT, finished_at TEXT, result_json TEXT
);
CREATE INDEX IF NOT EXISTS idx_device_scan_commands_pending ON device_scan_commands(device_id,status,created_at);
CREATE INDEX IF NOT EXISTS idx_device_scan_commands_owner ON device_scan_commands(owner_telegram_id,created_at DESC);

CREATE TABLE IF NOT EXISTS device_scan_status (
  device_id TEXT PRIMARY KEY REFERENCES devices(device_id) ON DELETE CASCADE,
  owner_telegram_id TEXT NOT NULL, store_id TEXT NOT NULL,
  state TEXT NOT NULL CHECK(state IN ('idle','starting','running','paused','completed','stopped','rejected','failed')),
  session_id TEXT, page_url TEXT,
  scanned INTEGER NOT NULL DEFAULT 0 CHECK(scanned >= 0),
  stored INTEGER NOT NULL DEFAULT 0 CHECK(stored >= 0),
  qualified INTEGER NOT NULL DEFAULT 0 CHECK(qualified >= 0),
  steps INTEGER NOT NULL DEFAULT 0 CHECK(steps >= 0),
  last_error TEXT, updated_at TEXT NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_device_scan_status_owner ON device_scan_status(owner_telegram_id,updated_at DESC);
