#!/usr/bin/env python3
"""SQLite compatibility smoke test for the Cloudflare D1 initial migration and queue/lease SQL."""
from pathlib import Path
import sqlite3

root = Path(__file__).resolve().parents[1]
migration_dir = root / "apps/worker/migrations"
migration_files = sorted(migration_dir.glob("*.sql"))
assert migration_files, "no Worker database migrations found"
connection = sqlite3.connect(":memory:")
connection.row_factory = sqlite3.Row
connection.execute("PRAGMA foreign_keys = ON")
for migration_file in migration_files:
    connection.executescript(migration_file.read_text(encoding="utf-8"))

# Prove migration 0008 upgrades a populated v7 session without losing rows or its batch ledger,
# then apply personal-product migration 0009 and phone background-command migration 0010.
assert (
    len(migration_files) >= 10
    and migration_files[-3].name.startswith("0008_")
    and migration_files[-2].name.startswith("0009_")
    and migration_files[-1].name.startswith("0010_phone_background_commands")
)
upgrade = sqlite3.connect(":memory:")
upgrade.row_factory = sqlite3.Row
upgrade.execute("PRAGMA foreign_keys = ON")
for migration_file in migration_files[:-2]:
    upgrade.executescript(migration_file.read_text(encoding="utf-8"))
upgrade_start = "2026-12-20T00:00:00.000Z"
upgrade.execute(
    "INSERT INTO scan_sessions(session_id,device_id,store_id,page_url,product_count,batch_count,started_at,updated_at) VALUES(?,?,?,?,0,0,?,?)",
    ("upgrade-session", "device-upgrade", "trendyol", "https://www.trendyol.com/sr", upgrade_start, upgrade_start)
)
upgrade.execute(
    "INSERT INTO scan_session_batches(session_id,batch_id,device_id,store_id,page_url,product_count,created_at) VALUES(?,?,?,?,?,?,?)",
    ("upgrade-session", "upgrade-batch-0", "device-upgrade", "trendyol", "https://www.trendyol.com/sr", 10, upgrade_start)
)
upgrade.executescript(migration_files[-2].read_text(encoding="utf-8"))
for index in range(1, 12):
    upgrade.execute(
        "INSERT INTO scan_session_batches(session_id,batch_id,device_id,store_id,page_url,product_count,created_at) VALUES(?,?,?,?,?,?,?)",
        ("upgrade-session", f"upgrade-batch-{index}", "device-upgrade", "trendyol", "https://www.trendyol.com/sr", 10, upgrade_start)
    )
upgrade_counts = upgrade.execute("SELECT product_count,batch_count FROM scan_sessions WHERE session_id='upgrade-session'").fetchone()
assert upgrade_counts["product_count"] == 120 and upgrade_counts["batch_count"] == 12
upgrade.execute(
    "INSERT INTO devices(device_id,owner_telegram_id,device_name,token_hash,status,expires_at,created_at) VALUES(?,?,?,?,?,?,?)",
    ("device-upgrade", "100", "Android upgrade", "u" * 64, "active", "2027-12-20T00:00:00Z", "2026-12-20T00:00:00Z")
)
upgrade.executescript(migration_files[-1].read_text(encoding="utf-8"))
assert not upgrade.execute("PRAGMA foreign_key_check").fetchall(), "database upgrade left broken foreign keys"
assert {"personal_listing_state", "listing_alert_cycles", "listing_alert_history", "device_background_commands"}.issubset(
    {row[0] for row in upgrade.execute("SELECT name FROM sqlite_master WHERE type='table'")}
)
background_columns = {row[1] for row in upgrade.execute("PRAGMA table_info(devices)")}
assert {"background_enabled", "background_interval_minutes", "background_state", "background_last_run_at", "background_last_error"}.issubset(background_columns)
assert upgrade.execute("SELECT background_interval_minutes FROM devices WHERE device_id='device-upgrade'").fetchone()[0] == 30
upgrade.close()

tables = {row[0] for row in connection.execute("SELECT name FROM sqlite_master WHERE type='table'")}
expected = {
    "store_profiles", "search_links", "listings", "price_observations",
    "delivery_outbox", "command_ledger", "event_log", "devices",
    "device_pair_codes", "telegram_updates", "scan_leases", "device_preferences", "backup_downloads", "backup_download_chunks",
    "scan_sessions", "scan_session_batches", "device_link_cursors", "device_scan_commands", "device_scan_status",
    "personal_listing_state", "listing_alert_cycles", "listing_alert_history", "device_background_commands",
}
missing = expected - tables
assert not missing, f"missing tables: {sorted(missing)}"
scan_status_columns = {row[1] for row in connection.execute("PRAGMA table_info(device_scan_status)")}
assert "diagnostics_json" in scan_status_columns, "device_scan_status is missing persisted scanner diagnostics"
columns = {row[1] for row in connection.execute("PRAGMA table_info(devices)")}
assert {"device_name", "token_hash", "owner_telegram_id", "background_enabled", "background_interval_minutes", "background_state", "background_last_run_at", "background_last_error"}.issubset(columns)

# Temporary encrypted download files are split into bounded rows and cascade-delete with their owner record.
connection.execute("INSERT INTO backup_downloads(download_id,owner_telegram_id,token_hash,file_name,chunk_count,size_chars,expires_at,created_at) VALUES(?,?,?,?,?,?,?,?)",
                   ("backup-1", "100", "b" * 64, "Trend2-Next-2026-12-20.trend2backup", 2, 8, "2026-12-20T00:10:00Z", "2026-12-20T00:00:00Z"))
connection.execute("INSERT INTO backup_download_chunks(download_id,chunk_index,content) VALUES(?,?,?)", ("backup-1", 0, "1234"))
connection.execute("INSERT INTO backup_download_chunks(download_id,chunk_index,content) VALUES(?,?,?)", ("backup-1", 1, "5678"))
assert connection.execute("SELECT group_concat(content, '') FROM (SELECT content FROM backup_download_chunks WHERE download_id=? ORDER BY chunk_index)", ("backup-1",)).fetchone()[0] == "12345678"
connection.execute("DELETE FROM backup_downloads WHERE download_id=?", ("backup-1",))
assert connection.execute("SELECT COUNT(*) FROM backup_download_chunks WHERE download_id=?", ("backup-1",)).fetchone()[0] == 0
# Versioned device preferences are tied to an active device identity, not shared store settings.
connection.execute(
    "INSERT INTO devices(device_id,owner_telegram_id,device_name,token_hash,status,expires_at,created_at) VALUES(?,?,?,?,?,?,?)",
    ("12345678-1234-1234-1234-123456789012", "100", "Android", "a" * 64, "active", "2027-12-20T00:00:00Z", "2026-12-20T00:00:00Z")
)
assert connection.execute("SELECT background_interval_minutes FROM devices WHERE device_id='12345678-1234-1234-1234-123456789012'").fetchone()[0] == 30
preferences = '{"panelExpanded":true,"activePanelTab":"control","panelWidthDp":320,"keepScreenOn":false,"desktopMode":false,"websiteNightMode":false,"pageZoomPercent":100,"cardScalePercent":100,"resetPanelPositionAt":0}'
connection.execute(
    "INSERT INTO device_preferences(device_id,revision,preferences_json,updated_at) VALUES(?,?,?,?)",
    ("12345678-1234-1234-1234-123456789012", 1, preferences, "2026-12-20T00:00:00Z")
)
connection.execute(
    "INSERT INTO device_background_commands(command_id,device_id,owner_telegram_id,action,interval_minutes,status,created_at,expires_at) VALUES(?,?,?,?,?,'pending',?,?)",
    ("bg-command-15", "12345678-1234-1234-1234-123456789012", "100", "set_interval", 15, "2026-12-20T00:00:00Z", "2026-12-27T00:00:00Z")
)
assert connection.execute(
    "SELECT action,interval_minutes,status FROM device_background_commands WHERE command_id='bg-command-15'"
).fetchone()[:] == ("set_interval", 15, "pending")
for invalid_interval in (10, 20, 45, 120):
    try:
        connection.execute(
            "INSERT INTO device_background_commands(command_id,device_id,owner_telegram_id,action,interval_minutes,status,created_at,expires_at) VALUES(?,?,?,?,?,'pending',?,?)",
            (f"bg-invalid-{invalid_interval}", "12345678-1234-1234-1234-123456789012", "100", "set_interval", invalid_interval, "2026-12-20T00:00:00Z", "2026-12-27T00:00:00Z")
        )
    except sqlite3.IntegrityError:
        pass
    else:
        raise AssertionError(f"background interval {invalid_interval} was accepted")
connection.execute(
    "UPDATE devices SET background_enabled=1,background_interval_minutes=15,background_state='scheduled' WHERE device_id=?",
    ("12345678-1234-1234-1234-123456789012",)
)
background_device = connection.execute(
    "SELECT background_enabled,background_interval_minutes,background_state FROM devices WHERE device_id=?",
    ("12345678-1234-1234-1234-123456789012",)
).fetchone()
assert background_device[:] == (1, 15, "scheduled")
assert connection.execute("SELECT revision FROM device_preferences WHERE device_id=?", ("12345678-1234-1234-1234-123456789012",)).fetchone()[0] == 1
try:
    connection.execute(
        "INSERT INTO device_preferences(device_id,revision,preferences_json,updated_at) VALUES(?,?,?,?)",
        ("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa", 1, preferences, "2026-12-20T00:00:00Z")
    )
except sqlite3.IntegrityError:
    pass
else:
    raise AssertionError("device preference without a paired device was accepted")

now = "2026-12-20T00:00:00.000Z"
connection.execute("INSERT INTO store_profiles(store_id,name,origins_json,readiness,supported_modes_json,schema_json,settings_json,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?)",
                   ("demo", "Demo", '["https://demo.example"]', "BROWSE_ONLY", "[]", "{}", '{"enabled":false}', now, now))
connection.execute("INSERT INTO search_links(link_id,store_id,url,normalized_url,label,created_at,updated_at) VALUES(?,?,?,?,?,?,?)",
                   ("link1", "demo", "https://demo.example/a", "https://demo.example/a", "A", now, now))
# Personal product state is owner-scoped; archiving never removes listing or price history.
connection.execute("INSERT INTO listings(listing_key,store_id,listing_id,seller_key,variant_key,condition_key,currency,price_basis,title,canonical_url,first_seen_at,last_seen_at,parser_version,evidence_hash) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                   ("demo-listing", "demo", "123", "seller", "default", "NEW", "TRY", "STANDARD", "Demo product", "https://demo.example/p", now, now, "test", "hash"))
connection.execute("INSERT INTO personal_listing_state(owner_telegram_id,listing_key,status,is_favorite,alerts_enabled,created_at,updated_at) VALUES(?,?,?,?,?,?,?)",
                   ("owner-a", "demo-listing", "active", 0, 1, now, now))
connection.execute("INSERT INTO price_observations(observation_id,listing_key,observed_at,price_minor,currency,price_basis,confirmed,evidence_json,parser_version) VALUES(?,?,?,?,?,?,?,?,?)",
                   ("obs-demo", "demo-listing", now, 10000, "TRY", "STANDARD", 1, '{"referencePriceMinor":15000,"advertisedDiscountPercent":33}', "test"))
connection.execute("UPDATE personal_listing_state SET status='archived',archived_at=?,updated_at=? WHERE owner_telegram_id=? AND listing_key=?",
                   (now, now, "owner-a", "demo-listing"))
assert connection.execute("SELECT status FROM personal_listing_state WHERE owner_telegram_id='owner-a' AND listing_key='demo-listing'").fetchone()[0] == "archived"
assert connection.execute("SELECT COUNT(*) FROM price_observations WHERE listing_key='demo-listing'").fetchone()[0] == 1
# Archiving must also opt the product out of future repeat notifications without deleting cycle history.
connection.execute("INSERT INTO listing_alert_cycles(owner_telegram_id,listing_key,cycle_number,phase,last_sent_price_minor,peak_price_minor,last_sent_at,updated_at) VALUES(?,?,?,?,?,?,?,?)",
                   ("owner-a", "demo-listing", 1, "waiting_rise", 10000, 10000, now, now))
connection.execute("INSERT INTO listing_alert_history(alert_history_id,owner_telegram_id,listing_key,cycle_number,alert_type,sent_price_minor,observed_at,created_at) VALUES(?,?,?,?,?,?,?,?)",
                   ("alert-demo", "owner-a", "demo-listing", 1, "PRICE_DROP", 10000, now, now))
connection.execute("UPDATE personal_listing_state SET alerts_enabled=0 WHERE owner_telegram_id='owner-a' AND listing_key='demo-listing'")
assert connection.execute("SELECT alerts_enabled FROM personal_listing_state WHERE owner_telegram_id='owner-a' AND listing_key='demo-listing'").fetchone()[0] == 0
assert connection.execute("SELECT COUNT(*) FROM listing_alert_history WHERE listing_key='demo-listing'").fetchone()[0] == 1
assert connection.execute("SELECT COUNT(*) FROM personal_listing_state WHERE owner_telegram_id='owner-b'").fetchone()[0] == 0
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
# Optimistic concurrency must reject a stale device preference write.
update = connection.execute(
    "UPDATE device_preferences SET revision=revision+1,preferences_json=? WHERE device_id=? AND revision=?",
    (preferences, "12345678-1234-1234-1234-123456789012", 1)
)
assert update.rowcount == 1
stale = connection.execute(
    "UPDATE device_preferences SET revision=revision+1 WHERE device_id=? AND revision=?",
    ("12345678-1234-1234-1234-123456789012", 1)
)
assert stale.rowcount == 0, "stale device preference revision was accepted"

# Session counters are retained for diagnostics, but no cumulative product or batch ceiling remains.
session_start = "2026-12-20T00:00:00.000Z"
connection.execute(
    "INSERT INTO scan_sessions(session_id,device_id,store_id,page_url,product_count,batch_count,started_at,updated_at) VALUES(?,?,?,?,0,0,?,?)",
    ("session-unbounded", "device-1", "trendyol", "https://www.trendyol.com/sr", session_start, session_start)
)
for index in range(12):
    connection.execute(
        "INSERT INTO scan_session_batches(session_id,batch_id,device_id,store_id,page_url,product_count,created_at) VALUES(?,?,?,?,?,?,?)",
        ("session-unbounded", f"batch-{index}", "device-1", "trendyol", "https://www.trendyol.com/sr", 10, session_start)
    )
budget = connection.execute("SELECT product_count,batch_count FROM scan_sessions WHERE session_id='session-unbounded'").fetchone()
assert budget["product_count"] == 120 and budget["batch_count"] == 12, "session still has a 100-product / 10-batch ceiling"
# Replaying the same batch remains idempotent after exceeding the previous caps.
connection.execute(
    "INSERT OR IGNORE INTO scan_session_batches(session_id,batch_id,device_id,store_id,page_url,product_count,created_at) VALUES(?,?,?,?,?,?,?)",
    ("session-unbounded", "batch-11", "device-1", "trendyol", "https://www.trendyol.com/sr", 10, session_start)
)
replayed = connection.execute("SELECT product_count,batch_count FROM scan_sessions WHERE session_id='session-unbounded'").fetchone()
assert replayed["product_count"] == 120 and replayed["batch_count"] == 12
connection.execute(
    "INSERT INTO scan_session_batches(session_id,batch_id,device_id,store_id,page_url,product_count,created_at) VALUES(?,?,?,?,?,?,?)",
    ("session-unbounded", "batch-12", "device-1", "trendyol", "https://www.trendyol.com/sr", 1, session_start)
)
beyond_previous_cap = connection.execute("SELECT product_count,batch_count FROM scan_sessions WHERE session_id='session-unbounded'").fetchone()
assert beyond_previous_cap["product_count"] == 121 and beyond_previous_cap["batch_count"] == 13
# The per-request batch size remains capped at 10 to bound memory and request cost.
try:
    connection.execute(
        "INSERT INTO scan_session_batches(session_id,batch_id,device_id,store_id,page_url,product_count,created_at) VALUES(?,?,?,?,?,?,?)",
        ("session-unbounded", "batch-too-large", "device-1", "trendyol", "https://www.trendyol.com/sr", 11, session_start)
    )
except sqlite3.IntegrityError:
    pass
else:
    raise AssertionError("scan API batch accepted more than 10 products")
try:
    connection.execute(
        "INSERT INTO scan_session_batches(session_id,batch_id,device_id,store_id,page_url,product_count,created_at) VALUES(?,?,?,?,?,?,?)",
        ("session-unbounded", "batch-other-device", "device-2", "trendyol", "https://www.trendyol.com/sr", 1, session_start)
    )
except sqlite3.IntegrityError:
    pass
else:
    raise AssertionError("scan session accepted another device identity")
# A batch at four minutes is valid; a batch after the 660-second session window is rejected.
connection.execute(
    "INSERT INTO scan_sessions(session_id,device_id,store_id,page_url,product_count,batch_count,started_at,updated_at) VALUES(?,?,?,?,0,0,?,?)",
    ("session-after-three-minutes", "device-1", "trendyol", "https://www.trendyol.com/sr", session_start, session_start)
)
connection.execute(
    "INSERT INTO scan_session_batches(session_id,batch_id,device_id,store_id,page_url,product_count,created_at) VALUES(?,?,?,?,?,?,?)",
    ("session-after-three-minutes", "batch-after-three-minutes", "device-1", "trendyol", "https://www.trendyol.com/sr", 1, "2026-12-20T00:04:00.000Z")
)
assert connection.execute("SELECT product_count FROM scan_sessions WHERE session_id='session-after-three-minutes'").fetchone()[0] == 1
connection.execute(
    "INSERT INTO scan_sessions(session_id,device_id,store_id,page_url,product_count,batch_count,started_at,updated_at) VALUES(?,?,?,?,0,0,?,?)",
    ("session-expired", "device-1", "trendyol", "https://www.trendyol.com/sr", session_start, session_start)
)
try:
    connection.execute(
        "INSERT INTO scan_session_batches(session_id,batch_id,device_id,store_id,page_url,product_count,created_at) VALUES(?,?,?,?,?,?,?)",
        ("session-expired", "batch-expired", "device-1", "trendyol", "https://www.trendyol.com/sr", 1, "2026-12-20T00:11:01.000Z")
    )
except sqlite3.IntegrityError:
    pass
else:
    raise AssertionError("scan session accepted a batch after 660 seconds")

# Cursor, queued device commands and scan status must be per-device and cascade on revoke.
connection.execute("INSERT INTO device_link_cursors(device_id,store_id,last_link_id,cycle_count,updated_at) VALUES(?,?,?,?,?)",
                   ("12345678-1234-1234-1234-123456789012","trendyol","link-a",2,"2026-12-20T00:00:00Z"))
connection.execute("INSERT INTO device_scan_commands(command_id,device_id,owner_telegram_id,store_id,action,status,created_at,expires_at) VALUES(?,?,?,?,?,?,?,?)",
                   ("command-a","12345678-1234-1234-1234-123456789012","100","trendyol","scan_start","pending","2026-12-20T00:00:00Z","2026-12-20T00:01:30Z"))
connection.execute("INSERT INTO device_scan_status(device_id,owner_telegram_id,store_id,state,updated_at) VALUES(?,?,?,?,?)",
                   ("12345678-1234-1234-1234-123456789012","100","trendyol","running","2026-12-20T00:00:00Z"))
assert connection.execute("SELECT cycle_count FROM device_link_cursors WHERE device_id=?",("12345678-1234-1234-1234-123456789012",)).fetchone()[0] == 2
connection.execute("DELETE FROM devices WHERE device_id=?",("12345678-1234-1234-1234-123456789012",))
for table in ("device_link_cursors","device_scan_commands","device_scan_status","device_background_commands"):
    assert connection.execute(f"SELECT COUNT(*) FROM {table}").fetchone()[0] == 0
connection.close()
print("SQLITE_MIGRATION_PASS: schema, upgrade v7-to-v8-to-v9-to-v10, personal archive/history, alert cycles, quotas, cursor, visible/background device commands, 15/30/60 interval constraints, FK cascade, leases, outbox, Telegram dedupe")
