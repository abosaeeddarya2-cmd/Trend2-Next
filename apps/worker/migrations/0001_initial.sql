PRAGMA foreign_keys = ON;

CREATE TABLE IF NOT EXISTS store_profiles (
  store_id TEXT PRIMARY KEY,
  name TEXT NOT NULL,
  origins_json TEXT NOT NULL,
  readiness TEXT NOT NULL,
  adapter_id TEXT,
  adapter_version TEXT,
  supported_modes_json TEXT NOT NULL,
  schema_json TEXT NOT NULL,
  settings_json TEXT NOT NULL,
  settings_version INTEGER NOT NULL DEFAULT 1,
  archived INTEGER NOT NULL DEFAULT 0,
  created_at TEXT NOT NULL,
  updated_at TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS search_links (
  link_id TEXT PRIMARY KEY,
  store_id TEXT NOT NULL REFERENCES store_profiles(store_id),
  url TEXT NOT NULL,
  normalized_url TEXT NOT NULL,
  label TEXT NOT NULL,
  enabled INTEGER NOT NULL DEFAULT 1,
  sort_order INTEGER NOT NULL DEFAULT 0,
  page_type TEXT NOT NULL DEFAULT 'unknown',
  state TEXT NOT NULL DEFAULT 'BROWSE_ONLY',
  created_at TEXT NOT NULL,
  updated_at TEXT NOT NULL,
  UNIQUE(store_id, normalized_url)
);

CREATE TABLE IF NOT EXISTS listings (
  listing_key TEXT PRIMARY KEY,
  store_id TEXT NOT NULL,
  listing_id TEXT NOT NULL,
  seller_key TEXT NOT NULL,
  variant_key TEXT NOT NULL,
  condition_key TEXT NOT NULL,
  currency TEXT NOT NULL,
  price_basis TEXT NOT NULL,
  title TEXT NOT NULL,
  canonical_url TEXT NOT NULL,
  image_url TEXT,
  first_seen_at TEXT NOT NULL,
  last_seen_at TEXT NOT NULL,
  parser_version TEXT NOT NULL,
  evidence_hash TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS price_observations (
  observation_id TEXT PRIMARY KEY,
  listing_key TEXT NOT NULL REFERENCES listings(listing_key),
  observed_at TEXT NOT NULL,
  price_minor INTEGER NOT NULL,
  currency TEXT NOT NULL,
  price_basis TEXT NOT NULL,
  confirmed INTEGER NOT NULL,
  evidence_json TEXT NOT NULL,
  parser_version TEXT NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_observations_listing_time ON price_observations(listing_key, observed_at DESC);

CREATE TABLE IF NOT EXISTS delivery_outbox (
  event_id TEXT PRIMARY KEY,
  idempotency_key TEXT NOT NULL UNIQUE,
  listing_key TEXT,
  payload_json TEXT NOT NULL,
  state TEXT NOT NULL CHECK(state IN ('pending','claimed','sent','retry','uncertain','dead_letter','cancelled')),
  attempts INTEGER NOT NULL DEFAULT 0,
  lease_id TEXT,
  lease_expires_at TEXT,
  telegram_message_id TEXT,
  last_error TEXT,
  next_attempt_at TEXT,
  created_at TEXT NOT NULL,
  updated_at TEXT NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_outbox_claim ON delivery_outbox(state, next_attempt_at, created_at);

CREATE TABLE IF NOT EXISTS command_ledger (
  command_id TEXT PRIMARY KEY,
  idempotency_key TEXT NOT NULL UNIQUE,
  actor_id TEXT NOT NULL,
  action TEXT NOT NULL,
  payload_json TEXT NOT NULL,
  status TEXT NOT NULL CHECK(status IN ('created','queued','claimed','executing','succeeded','failed','uncertain','cancelled')),
  result_json TEXT,
  created_at TEXT NOT NULL,
  updated_at TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS event_log (
  event_id TEXT PRIMARY KEY,
  actor_id TEXT,
  component TEXT NOT NULL,
  severity TEXT NOT NULL,
  event_type TEXT NOT NULL,
  details_json TEXT NOT NULL,
  created_at TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS devices (
  device_id TEXT PRIMARY KEY,
  owner_telegram_id TEXT NOT NULL,
  device_name TEXT NOT NULL DEFAULT 'Android',
  token_hash TEXT NOT NULL UNIQUE,
  status TEXT NOT NULL CHECK(status IN ('pending','active','revoked')),
  expires_at TEXT NOT NULL,
  created_at TEXT NOT NULL,
  last_seen_at TEXT
);

CREATE TABLE IF NOT EXISTS device_pair_codes (
  code_hash TEXT PRIMARY KEY,
  owner_telegram_id TEXT NOT NULL,
  expires_at TEXT NOT NULL,
  used_at TEXT,
  attempts INTEGER NOT NULL DEFAULT 0,
  created_at TEXT NOT NULL
);


CREATE TABLE IF NOT EXISTS telegram_updates (
  update_id INTEGER PRIMARY KEY,
  status TEXT NOT NULL CHECK(status IN ('processing','sent','uncertain','rejected')),
  chat_id TEXT,
  message_id TEXT,
  last_error TEXT,
  created_at TEXT NOT NULL,
  updated_at TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS scan_leases (
  store_id TEXT NOT NULL,
  link_id TEXT NOT NULL,
  owner_id TEXT NOT NULL,
  fencing_token INTEGER NOT NULL,
  expires_at TEXT NOT NULL,
  updated_at TEXT NOT NULL,
  PRIMARY KEY(store_id, link_id)
);
CREATE INDEX IF NOT EXISTS idx_scan_leases_expiry ON scan_leases(expires_at);
