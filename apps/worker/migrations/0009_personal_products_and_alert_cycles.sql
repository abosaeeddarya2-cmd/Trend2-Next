PRAGMA foreign_keys = ON;

-- Per-owner product library metadata. Archiving removes a product from the active UI,
-- but never deletes its listing or confirmed price observations.
CREATE TABLE IF NOT EXISTS personal_listing_state (
  owner_telegram_id TEXT NOT NULL,
  listing_key TEXT NOT NULL REFERENCES listings(listing_key) ON DELETE CASCADE,
  status TEXT NOT NULL DEFAULT 'active' CHECK(status IN ('active','archived')),
  is_favorite INTEGER NOT NULL DEFAULT 0 CHECK(is_favorite IN (0,1)),
  alerts_enabled INTEGER NOT NULL DEFAULT 1 CHECK(alerts_enabled IN (0,1)),
  created_at TEXT NOT NULL,
  updated_at TEXT NOT NULL,
  archived_at TEXT,
  PRIMARY KEY(owner_telegram_id, listing_key)
);
CREATE INDEX IF NOT EXISTS idx_personal_listing_owner_status
  ON personal_listing_state(owner_telegram_id, status, is_favorite, updated_at DESC);

-- Exactly one live notification cycle per owner/listing. A new message can only be
-- created after the last sent price has risen and then fallen from the new peak.
CREATE TABLE IF NOT EXISTS listing_alert_cycles (
  owner_telegram_id TEXT NOT NULL,
  listing_key TEXT NOT NULL REFERENCES listings(listing_key) ON DELETE CASCADE,
  cycle_number INTEGER NOT NULL DEFAULT 1 CHECK(cycle_number >= 1),
  phase TEXT NOT NULL CHECK(phase IN ('waiting_rise','armed')),
  last_sent_price_minor INTEGER NOT NULL CHECK(last_sent_price_minor > 0),
  peak_price_minor INTEGER NOT NULL CHECK(peak_price_minor > 0),
  last_sent_at TEXT NOT NULL,
  armed_at TEXT,
  updated_at TEXT NOT NULL,
  PRIMARY KEY(owner_telegram_id, listing_key)
);
CREATE INDEX IF NOT EXISTS idx_alert_cycles_phase ON listing_alert_cycles(owner_telegram_id, phase, updated_at DESC);

CREATE TABLE IF NOT EXISTS listing_alert_history (
  alert_history_id TEXT PRIMARY KEY,
  owner_telegram_id TEXT NOT NULL,
  listing_key TEXT NOT NULL REFERENCES listings(listing_key) ON DELETE CASCADE,
  cycle_number INTEGER NOT NULL CHECK(cycle_number >= 1),
  alert_type TEXT NOT NULL,
  sent_price_minor INTEGER NOT NULL CHECK(sent_price_minor > 0),
  reference_price_minor INTEGER,
  observed_at TEXT NOT NULL,
  created_at TEXT NOT NULL,
  UNIQUE(owner_telegram_id, listing_key, cycle_number)
);
CREATE INDEX IF NOT EXISTS idx_alert_history_owner_time
  ON listing_alert_history(owner_telegram_id, created_at DESC);