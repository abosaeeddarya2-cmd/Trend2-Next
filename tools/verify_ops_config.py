#!/usr/bin/env python3
"""Validate the deployable Cloudflare control-plane package without contacting Cloudflare."""
from pathlib import Path
import re
import subprocess
import sys
import tomllib

ROOT = Path(__file__).resolve().parents[1]
WORKER = ROOT / "apps" / "worker"
config_path = WORKER / "wrangler.toml"
errors = []

try:
    config = tomllib.loads(config_path.read_text(encoding="utf-8"))
except Exception as exc:
    print(f"FAIL: invalid wrangler.toml: {exc}", file=sys.stderr)
    raise SystemExit(1)

def require(condition: bool, message: str) -> None:
    if not condition:
        errors.append(message)

require(config.get("name") == "trend2-next-api", "Worker name mismatch")
require(config.get("main") == "src/index.js", "Worker entry point mismatch")
assets = config.get("assets", {})
require(assets.get("binding") == "ASSETS", "Static assets binding must be ASSETS")
require((WORKER / assets.get("directory", "")).resolve().is_dir(), "Mini App asset directory is missing")

databases = config.get("d1_databases", [])
require(len(databases) == 1, "Exactly one dedicated D1 database binding is expected")
if databases:
    db = databases[0]
    require(db.get("binding") == "DB", "D1 binding must be DB")
    require(db.get("database_name") == "trend2-next-staging", "Unexpected D1 database name")
    migration_dir = (WORKER / db.get("migrations_dir", "")).resolve()
    require(migration_dir.is_dir(), "D1 migration directory is missing")
    migrations = sorted(migration_dir.glob("*.sql"))
    require(len(migrations) >= 2, "Expected versioned initial and device-preferences D1 migrations")
    require(any(path.name == "0001_initial.sql" for path in migrations), "Initial D1 migration is missing")
    require(any(path.name == "0002_device_preferences.sql" for path in migrations), "Device preferences D1 migration is missing")
    dbid = str(db.get("database_id", ""))
    require(dbid == "REPLACE_WITH_STAGING_D1_ID" or bool(re.fullmatch(r"[0-9a-fA-F-]{20,}", dbid)),
            "D1 database_id must be a placeholder or a valid-looking ID")

producers = config.get("queues", {}).get("producers", [])
consumers = config.get("queues", {}).get("consumers", [])
require(any(x.get("binding") == "DELIVERY_QUEUE" and x.get("queue") == "trend2-next-telegram-delivery" for x in producers),
        "Telegram delivery queue producer binding is missing")
require(any(x.get("queue") == "trend2-next-telegram-delivery" for x in consumers),
        "Telegram delivery queue consumer is missing")

vars_file = WORKER / ".dev.vars.example"
vars_text = vars_file.read_text(encoding="utf-8")
for key in ("TELEGRAM_BOT_TOKEN", "TELEGRAM_WEBHOOK_SECRET", "OWNER_TELEGRAM_IDS", "MINI_APP_URL"):
    require(re.search(rf"(?m)^{key}=", vars_text) is not None, f"Local variables template is missing {key}")
require("replace_me" in vars_text, "Example variables must remain placeholders, not secrets")
require((ROOT / "docs" / "SERVER_DEPLOY_AR.md").is_file(), "Arabic server deployment guide is missing")

for script in ("tools/deploy_cloudflare.sh", "tools/set_telegram_webhook.sh"):
    result = subprocess.run(["bash", "-n", str(ROOT / script)], capture_output=True, text=True)
    require(result.returncode == 0, f"Shell syntax failed for {script}: {result.stderr.strip()}")

deploy_script = (ROOT / "tools" / "deploy_cloudflare.sh").read_text(encoding="utf-8")
require("d1 migrations apply trend2-next-staging --remote" in deploy_script,
        "Cloudflare deployment must apply all pending versioned D1 migrations")

manifest = (ROOT / "apps" / "android" / "app" / "build.gradle.kts").read_text(encoding="utf-8")
require('applicationId = "com.trend2.app"' in manifest, "Android applicationId drifted from update contract")

if errors:
    for error in errors:
        print(f"FAIL: {error}", file=sys.stderr)
    raise SystemExit(1)
print("OPS_CONFIG_PASS: Wrangler, D1, queues, secrets template, deploy scripts and Android package identity")
