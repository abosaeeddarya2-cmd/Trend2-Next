#!/usr/bin/env python3
"""SQLite compatibility smoke test for the Cloudflare D1 initial migration and queue/lease SQL."""
from pathlib import Path
import sqlite3

root = Path(__file__).resolve().parents[1]
sql = (root / "apps/worker/migrations/0001_initial.sql").read_text(encoding="utf-8")
connection = sqlite3.connect(":memory:")
connection.row_factory = sqlite3.Row
connection.execute("PRAGMA foreign_keys = ON")
connection.executescript(sql)
tables = {row[0] for row in connection.execute("SELECT name FROM sqlite_master WHERE type='table'")}
expected = {
    "store_profiles", "search_links", "listings", "price_observations",
    "delivery_outbox", "command_ledger", "event_log", "devices",
    "device_pair_codes", "telegram_updates", "scan_leases",
}
missing = expected - tables
assert not missing, f"missing tables: {sorted(missing)}"
columns = {row[1] for row in connection.execute("PRAGMA table_info(devices)")}
assert {"device_name", "token_hash", "owner_telegram_id"}.issubset(columns)

now = "2026-12-20T00:00:00.000Z"
connection.execute("INSERT INTO store_profiles(store_id,name,origins_json,readiness,supported_modes_json,schema_json,settings_json,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?)",
                   ("demo", "Demo", '["https://demo.example"]', "BROWSE_ONLY", "[]", "{}", '{"enabled":false}', now, now))
connection.execute("INSERT INTO search_links(link_id,store_id,url,normalized_url,label,created_at,updated_at) VALUES(?,?,?,?,?,?,?)",
                   ("link1", "demo", "https://demo.example/a", "https://demo.example/a", "A", now, now))
try:
    connection.execute("INSERT INTO search_links(link_id,store_id,url,normalized_url,label,created_at,updated_at) VALUES(?,?,?,?,?,?,?)",
                       ("link2", "demo", "https://demo.example/a", "https://demo.example/a", "Duplicate", now, now))
except sqlite3.IntegrityError:
    pass
else:
    raise AssertionError("duplicate per-store normalized URL was accepted")

# Verify distributed lease acquisition and fencing semantics with SQLite UPSERT RETURNING.
def acquire_lease(owner, at, expires):
    return connection.execute("""INSERT INTO scan_leases(store_id,link_id,owner_id,fencing_token,expires_at,updated_at)
      VALUES('demo','link1',?,1,?,?)
      ON CONFLICT(store_id,link_id) DO UPDATE SET
        owner_id=excluded.owner_id,
        fencing_token=CASE WHEN scan_leases.expires_at<=excluded.updated_at THEN scan_leases.fencing_token+1 ELSE scan_leases.fencing_token END,
        expires_at=excluded.expires_at, updated_at=excluded.updated_at
      WHERE scan_leases.expires_at<=excluded.updated_at OR scan_leases.owner_id=excluded.owner_id
      RETURNING fencing_token,expires_at""", (owner, expires, at)).fetchone()

first_lease = acquire_lease("worker-a", "2026-12-20T00:00:00Z", "2026-12-20T00:00:30Z")
assert first_lease["fencing_token"] == 1
blocked = acquire_lease("worker-b", "2026-12-20T00:00:10Z", "2026-12-20T00:00:40Z")
assert blocked is None, "second worker acquired an active lease"
takeover = acquire_lease("worker-b", "2026-12-20T00:00:31Z", "2026-12-20T00:01:01Z")
assert takeover["fencing_token"] == 2, "fencing token did not increment on expired lease takeover"

# Verify idempotent durable outbox insert and atomic 5-item claim query.
for i in range(12):
    connection.execute("INSERT OR IGNORE INTO delivery_outbox(event_id,idempotency_key,payload_json,state,created_at,updated_at) VALUES(?,?,?,'pending',?,?)",
                       (f"evt{i}", f"idem{i}", '{"product":"demo"}', now, now))
connection.execute("INSERT OR IGNORE INTO delivery_outbox(event_id,idempotency_key,payload_json,state,created_at,updated_at) VALUES(?,?,?,'pending',?,?)",
                   ("evt-duplicate", "idem0", '{}', now, now))
assert connection.execute("SELECT COUNT(*) FROM delivery_outbox").fetchone()[0] == 12
claim_sql = """WITH candidates AS (
    SELECT event_id FROM delivery_outbox WHERE state IN ('pending','retry') AND (next_attempt_at IS NULL OR next_attempt_at<=?)
    ORDER BY created_at ASC LIMIT ?
  )
  UPDATE delivery_outbox SET state='claimed',lease_id=?,lease_expires_at=?,attempts=attempts+1,updated_at=?
  WHERE event_id IN (SELECT event_id FROM candidates) AND state IN ('pending','retry')
  RETURNING event_id,idempotency_key,payload_json,state,attempts,lease_id,lease_expires_at"""
claimed = connection.execute(claim_sql, (now, 5, "delivery-worker", "2026-12-20T00:00:30Z", now)).fetchall()
assert len(claimed) == 5
connection.execute("UPDATE delivery_outbox SET state='uncertain',lease_id=NULL,lease_expires_at=NULL,last_error='CLAIM_LEASE_EXPIRED_RESULT_UNKNOWN',updated_at=? WHERE state='claimed' AND lease_expires_at<=?",
                   ("2026-12-20T00:00:31Z", "2026-12-20T00:00:31Z"))
assert connection.execute("SELECT COUNT(*) FROM delivery_outbox WHERE state='uncertain'").fetchone()[0] == 5
assert connection.execute("SELECT COUNT(*) FROM delivery_outbox WHERE state='pending'").fetchone()[0] == 7

# Verify the Telegram update ledger rejects duplicated webhook update IDs.
connection.execute("INSERT OR IGNORE INTO telegram_updates(update_id,status,chat_id,created_at,updated_at) VALUES(1,'processing','100',?,?)", (now, now))
connection.execute("INSERT OR IGNORE INTO telegram_updates(update_id,status,chat_id,created_at,updated_at) VALUES(1,'processing','100',?,?)", (now, now))
assert connection.execute("SELECT COUNT(*) FROM telegram_updates WHERE update_id=1").fetchone()[0] == 1
connection.close()
print("SQLITE_MIGRATION_PASS: schema, FK, unique links, fencing leases, outbox claims, uncertain state, Telegram dedupe")
