CREATE TABLE IF NOT EXISTS device_preferences (
  device_id TEXT PRIMARY KEY REFERENCES devices(device_id) ON DELETE CASCADE,
  revision INTEGER NOT NULL DEFAULT 1,
  preferences_json TEXT NOT NULL,
  updated_at TEXT NOT NULL
);
