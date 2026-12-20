#!/usr/bin/env bash
set -Eeuo pipefail

command -v curl >/dev/null 2>&1 || { echo "curl is required" >&2; exit 1; }
read -r -p "Worker HTTPS base URL (for example https://trend2-next-api.<account>.workers.dev): " WORKER_URL
WORKER_URL="${WORKER_URL%/}"
[[ "$WORKER_URL" == https://* ]] || { echo "Worker URL must use HTTPS" >&2; exit 1; }
read -r -s -p "Telegram Bot Token: " BOT_TOKEN; echo
read -r -s -p "TELEGRAM_WEBHOOK_SECRET (must exactly match the Worker secret): " WEBHOOK_SECRET; echo
[[ -n "$BOT_TOKEN" && ${#WEBHOOK_SECRET} -ge 32 ]] || { echo "Missing token or webhook secret shorter than 32 characters" >&2; exit 1; }

curl --fail-with-body --silent --show-error -X POST "https://api.telegram.org/bot${BOT_TOKEN}/setWebhook" \
  --data-urlencode "url=${WORKER_URL}/telegram/webhook" \
  --data-urlencode "secret_token=${WEBHOOK_SECRET}" \
  --data-urlencode 'allowed_updates=["message","edited_message"]'
echo
echo "Webhook request submitted. Confirm Telegram returned ok=true."
unset BOT_TOKEN WEBHOOK_SECRET
