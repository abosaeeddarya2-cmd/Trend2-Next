#!/usr/bin/env python3
"""Static contract checks for the seven-section control center across Android, Telegram Mini App and Worker."""
from pathlib import Path

android = Path("apps/android/app/src/main/java/com/trend2/app/MainActivity.kt").read_text(encoding="utf-8")
backup_crypto = Path("apps/android/app/src/main/java/com/trend2/app/BackupCrypto.kt").read_text(encoding="utf-8")
mini_html = Path("apps/miniapp/index.html").read_text(encoding="utf-8")
mini_js = Path("apps/miniapp/app.js").read_text(encoding="utf-8")
worker = Path("apps/worker/src/index.js").read_text(encoding="utf-8")
repository = Path("apps/worker/src/repository.js").read_text(encoding="utf-8")
migration = Path("apps/worker/migrations/0001_initial.sql").read_text(encoding="utf-8")
device_preferences_migration = Path("apps/worker/migrations/0002_device_preferences.sql").read_text(encoding="utf-8")
personal_products_migration = Path("apps/worker/migrations/0009_personal_products_and_alert_cycles.sql").read_text(encoding="utf-8")
widget = Path("apps/android/app/src/main/java/com/trend2/app/Trend2ProductsWidget.kt").read_text(encoding="utf-8")

tabs = {
    "control": "التحكم",
    "links": "الروابط",
    "offers": "العروض",
    "monitor": "المراقبة",
    "more": "المزيد",
    "backup": "النسخ",
    "stores": "المتاجر",
}
checks = {}
for key, label in tabs.items():
    checks[f"miniapp_has_{key}_tab"] = f'data-tab="{key}"' in mini_html
    checks[f"miniapp_has_{key}_panel"] = f'data-panel="{key}"' in mini_html
    checks[f"android_has_{key}_tab"] = f'"{key}" to "{label}"' in android
    checks[f"android_has_{key}_content"] = f'"{key}" ->' in android

checks.update({
    "miniapp_uses_shared_store_settings_api": "'/stores" in mini_js and "/settings" in mini_js,
    "miniapp_bulk_links_are_bounded": "entries.length > 50" in mini_js,
    "miniapp_link_preflight_checks_store_origin": "const validUrls = []" in mini_js and "النطاق لا يطابق المتجر المحدد" in mini_js,
    "miniapp_bulk_links_retain_failed_rows_and_original_label_indexes": "failures.push({ index: entry.index, raw: entry.raw" in mini_js and "failures.push({ index: item.index, raw: item.raw" in mini_js and "failures.map((item) => item.raw).join('\\n')" in mini_js and "labelLines[item.index]" in mini_js,
    "miniapp_bulk_link_errors_are_sorted_by_original_input_line": "failures.sort((a, b) => a.index - b.index)" in mini_js and "item.index + 1" in mini_js,
    "miniapp_exposes_foreground_paired_device_controls": all(identifier in mini_html for identifier in ('id="start-scan"','id="scan-pause"','id="scan-resume"','id="scan-stop"','id="scan-next"','id="scan-refresh"')),
    "miniapp_scan_buttons_use_owner_authenticated_device_command_api": "requestDeviceCommand" in mini_js and "api('/device-scan/commands'" in mini_js and "api('/scan/status')" in mini_js,
    "miniapp_displays_per_device_extraction_diagnostics": "d.cardNotFound" in mini_js and "d.priceNotFound" in mini_js and "d.uploadFailed" in mini_js and "d.serverStored" in mini_js,
    "worker_health_distinguishes_android_scanner_from_server_runner": "ANDROID_VISIBLE_PAGE_ONLY" in worker and "androidVisiblePageScanner: true" in worker and "scannerRunner: false" in worker,
    "worker_status_persists_structured_scan_diagnostics": "diagnostics_json" in repository and "sourceDiagnostics" in repository and "serverStored" in repository and "diagnostics: parse(row.diagnostics_json, {})" in repository,
    "worker_link_cursor_can_advance_after_current_visible_url": "currentUrl" in worker and "pageCurrent" in repository and "searchKey(currentUrl)" in repository,
    "miniapp_device_command_buttons_have_live_event_handlers": all(identifier in mini_js for identifier in ("$('scan-pause').addEventListener","$('scan-resume').addEventListener","$('scan-stop').addEventListener","$('scan-next').addEventListener","$('scan-refresh').addEventListener")),
    "miniapp_backup_uses_telegram_native_download": "tg.downloadFile({ url: prepared.url, file_name: prepared.fileName }" in mini_js and "backup/downloads" in mini_js,
    "miniapp_backup_keeps_browser_download_fallback": "setTimeout(() => URL.revokeObjectURL(url), 60_000)" in mini_js,
    "miniapp_bulk_links_use_per_store_api": "/stores/' + storeId + '/links" in mini_js,
    "miniapp_monitor_uses_worker_summary": "api('/dashboard/summary')" in mini_js,
    "miniapp_monitor_uses_owner_event_feed": "api('/events?limit=30')" in mini_js,
    "miniapp_offers_use_real_listings_endpoint": "api('/listings" in mini_js,
    "miniapp_offers_filter_by_store": "listings-store" in mini_html and "storeId=" in mini_js,
    "miniapp_health_uses_worker_health": "fetch('/health'" in mini_js,
    "miniapp_health_reports_d1_telegram_miniapp_runner_and_image_capabilities": all(field in mini_js for field in ("data.databaseConfigured", "data.telegramConfigured", "data.miniAppConfigured", "data.capabilities?.androidVisiblePageScanner", "data.capabilities?.scannerRunner", "data.capabilities?.imageWorker")),
    "miniapp_pairing_refreshes_health_before_each_pair_code": "const health = await refreshHealth();" in mini_js,
    "miniapp_image_policy_discloses_unpublished_fetch_worker": "عامل جلب الصور غير منشور في هذه النسخة" in mini_js,
    "miniapp_pairing_checks_health_dependencies_before_creating_code": "const health = await refreshHealth();" in mini_js and "TELEGRAM_BOT_TOKEN" in mini_js and "قاعدة D1 غير مهيأة" in mini_js,
    "miniapp_health_is_read_before_telegram_authentication": "await refreshHealth();" in mini_js and mini_js.index("await refreshHealth();") < mini_js.index("if (!tg?.initData)"),
    "miniapp_backup_uses_pbkdf2_aes_gcm": "PBKDF2-SHA256" in mini_js and "AES-256-GCM" in mini_js and "iterations: 310000" in mini_js,
    "miniapp_backup_uses_server_export_restore": "api('/backup/export')" in mini_js and "api('/backup/restore'" in mini_js,
    "android_uses_same_backup_format": "trend2-next-encrypted-backup" in android and "PBKDF2-SHA256" in android and "AES-256-GCM" in android,
    "android_backup_uses_same_kdf_work_factor": "BackupCrypto.ITERATIONS" in android and "const val ITERATIONS = 310_000" in backup_crypto and "PBKDF2WithHmacSHA256" in backup_crypto,
    "android_reads_shared_links": "/api/v1/stores/$storeId/links" in android and "fetchRemoteLinks" in android,
    "android_reads_shared_listings": "/api/v1/listings" in android and "fetchRemoteListings" in android,
    "android_reads_shared_monitoring": "/api/v1/dashboard/summary" in android and "/api/v1/events" in android,
    "android_reads_shared_backup_api": "/api/v1/backup/export" in android and "/api/v1/backup/restore" in android,
    "worker_has_authenticated_dashboard_route": "url.pathname === '/api/v1/dashboard/summary'" in worker,
    "worker_has_authenticated_listings_route": "url.pathname === '/api/v1/listings'" in worker,
    "worker_has_authenticated_events_route": "url.pathname === '/api/v1/events'" in worker,
    "worker_has_authenticated_backup_routes": "url.pathname === '/api/v1/backup/export'" in worker and "url.pathname === '/api/v1/backup/restore'" in worker,
    "worker_has_token_protected_telegram_backup_download": "backupDownloadRoute" in worker and "https://web.telegram.org" in worker and "content-disposition" in worker,
    "worker_dashboard_reports_scanner_unconfigured": "scannerConfigured: false" in repository and "scannerStatus: 'ANDROID_VISIBLE_PAGE_ONLY'" in repository and "androidVisiblePageScanner: true" in repository,
    "backup_restore_forces_scanning_disabled": "enabled: false" in repository and "scanningEnabled: false" in repository,
    "backup_excludes_device_and_delivery_secrets": "device tokens" in repository and "delivery outbox" in repository,
    "server_has_durable_event_log": "CREATE TABLE IF NOT EXISTS event_log" in migration and "INSERT INTO event_log" in repository,
    "scanner_start_remains_fail_closed": "SCAN_RUNNER_NOT_IMPLEMENTED" in worker and "await env.SCAN_QUEUE.send({ commandId" not in worker,
    "image_policy_is_configurable_and_post_qualification": "imageAfterMatch" in android and "imageAfterMatch = true" in Path("packages/core/src/evidence.js").read_text(encoding="utf-8") and "imageAfterMatch !== true" in Path("packages/core/src/evidence.js").read_text(encoding="utf-8"),
    "device_preferences_have_foreign_key_migration": "CREATE TABLE IF NOT EXISTS device_preferences" in device_preferences_migration and "REFERENCES devices(device_id) ON DELETE CASCADE" in device_preferences_migration,
    "worker_has_owner_scoped_device_preferences": "getDevicePreferencesForOwner" in repository and "updateDevicePreferencesForOwner" in repository and "/preferences" in worker,
    "worker_has_paired_device_preference_endpoint": "'/api/v1/device/preferences'" in worker and "actor.actorType !== 'device'" in worker,
    "worker_device_preferences_use_revision_conflicts": "DEVICE_PREFERENCES_CONFLICT" in repository and "expectedRevision" in repository,
    "telegram_lists_device_preferences_per_paired_device": "device.preferences" in mini_js and "device.preferences_revision" in mini_js,
    "telegram_saves_revisioned_device_preferences": "'/devices/' + device.device_id + '/preferences'" in mini_js and "expectedRevision" in mini_js,
    "telegram_exposes_screen_desktop_night_zoom_card_size_and_tab": all(field in mini_js for field in ("keepScreenOn", "desktopMode", "websiteNightMode", "pageZoomPercent", "cardScalePercent", "panelWidthDp", "panelExpanded", "activePanelTab")),
    "telegram_panel_dimensions_follow_android_corner_resize_not_width_slider": "panelHeightDp" in mini_js and "range('panelWidthDp'" not in mini_js and "زواياها الأربع" in mini_js and "panelWidthDp: Number(prefs.panelWidthDp ?? 320)" in mini_js,
    "android_reads_device_preferences_from_worker": '"/api/v1/device/preferences"' in android and "fetchRemoteDevicePreferences" in android,
    "android_pushes_revisioned_device_preferences_to_worker": "updateRemoteDevicePreferences" in android and "devicePreferencesRevision" in android,
    "android_applies_remote_panel_and_display_settings": all(field in android for field in ("applyRemoteDevicePreferences", "panelExpanded", "panelWidthDp", "resetPanelPositionAt")),
    "worker_has_owner_scoped_personal_product_library_and_history_routes": "'/api/v1/my-products'" in worker and "personalHistoryRoute" in worker and "personalProductRoute" in worker,
    "worker_personal_products_filters_are_owner_scoped": "repository.listPersonalListings(actor.userId" in worker and "repository.getPersonalPriceHistory(actor.userId" in worker,
    "worker_ingest_registers_personal_listing_for_scan_owner": "persistScannedObservations(rows, actor.userId)" in worker and "INSERT OR IGNORE INTO personal_listing_state" in repository,
    "worker_archive_is_non_destructive_and_disables_alerts": "status === 'archived'" in repository and "? 0" in repository and "UPDATE personal_listing_state SET" in repository,
    "worker_alert_cycle_uses_core_state_machine_and_cycle_idempotency": "advanceAlertCycle" in repository and "trend2-alert-cycle" in worker and "commitAlertCycle" in worker,
    "worker_accepts_only_single_matching_item_for_product_detail_page": "PRODUCT_DETAIL_PAGE_REQUIRES_EXACTLY_ITS_OWN_PRODUCT" in worker and "PRODUCT_DETAIL_PAGE_ID_MISMATCH" in worker and "productIdFromPath" in worker,
    "worker_personal_product_schema_preserves_archive_and_alert_history": all(value in personal_products_migration for value in ("personal_listing_state", "listing_alert_cycles", "listing_alert_history", "UNIQUE(owner_telegram_id, listing_key, cycle_number)")),
    "android_widget_and_worker_product_library_are_connected": "savePersonalWidgetSnapshot" in android and "fetchPersonalListings" in android and "imageUrl" in widget and "ImageProvider(bitmap)" in widget and "latestConfirmed" not in widget,
})
failed = [name for name, ok in checks.items() if not ok]
for name, ok in checks.items():
    print(f"{'PASS' if ok else 'FAIL'} {name}")
if failed:
    raise SystemExit("CONTROL_CENTER_CONTRACT_FAIL: " + ", ".join(failed))
print(f"CONTROL_CENTER_CONTRACT_PASS: {len(checks)}/{len(checks)}")
