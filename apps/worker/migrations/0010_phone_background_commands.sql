PRAGMA foreign_keys = ON;

-- Long-lived command inbox for the paired Android phone. Unlike visible scan commands,
-- these commands do not require the phone to have checked in during the last 60 seconds
-- and are not discarded after 90 seconds. The phone claims them on its next WorkManager poll.
ALTER TABLE devices ADD COLUMN background_enabled INTEGER NOT NULL DEFAULT 0
  CHECK(background_enabled IN (0,1));
ALTER TABLE devices ADD COLUMN background_interval_minutes INTEGER NOT NULL DEFAULT 30
  CHECK(background_interval_minutes IN (15,30,60));
ALTER TABLE devices ADD COLUMN background_state TEXT NOT NULL DEFAULT 'disabled'
  CHECK(background_state IN ('disabled','scheduled','waiting_for_approved_source','running','completed','failed'));
ALTER TABLE devices ADD COLUMN background_last_run_at TEXT;
ALTER TABLE devices ADD COLUMN background_last_error TEXT;

CREATE TABLE IF NOT EXISTS device_background_commands (
  command_id TEXT PRIMARY KEY,
  device_id TEXT NOT NULL REFERENCES devices(device_id) ON DELETE CASCADE,
  owner_telegram_id TEXT NOT NULL,
  action TEXT NOT NULL CHECK(action IN ('enable','disable','run_now','set_interval')),
  interval_minutes INTEGER CHECK(interval_minutes IS NULL OR interval_minutes IN (15,30,60)),
  status TEXT NOT NULL CHECK(status IN ('pending','claimed','completed','rejected','failed','expired')),
  created_at TEXT NOT NULL,
  expires_at TEXT NOT NULL,
  claimed_at TEXT,
  finished_at TEXT,
  result_json TEXT
);

CREATE INDEX IF NOT EXISTS idx_device_background_commands_pending
  ON device_background_commands(device_id,status,created_at);
CREATE INDEX IF NOT EXISTS idx_device_background_commands_owner
  ON device_background_commands(owner_telegram_id,created_at DESC);
