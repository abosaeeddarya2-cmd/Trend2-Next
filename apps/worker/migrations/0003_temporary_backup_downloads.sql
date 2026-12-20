PRAGMA foreign_keys = ON;

CREATE TABLE IF NOT EXISTS backup_downloads (
  download_id TEXT PRIMARY KEY,
  owner_telegram_id TEXT NOT NULL,
  token_hash TEXT NOT NULL,
  file_name TEXT NOT NULL,
  chunk_count INTEGER NOT NULL CHECK(chunk_count BETWEEN 1 AND 80),
  size_chars INTEGER NOT NULL CHECK(size_chars BETWEEN 1 AND 7000000),
  expires_at TEXT NOT NULL,
  created_at TEXT NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_backup_downloads_owner_expiry ON backup_downloads(owner_telegram_id, expires_at);
CREATE TABLE IF NOT EXISTS backup_download_chunks (
  download_id TEXT NOT NULL REFERENCES backup_downloads(download_id) ON DELETE CASCADE,
  chunk_index INTEGER NOT NULL CHECK(chunk_index BETWEEN 0 AND 79),
  content TEXT NOT NULL,
  PRIMARY KEY(download_id, chunk_index)
);
