#!/usr/bin/env python3
"""Static contract checks for Android integration paths unavailable to JVM tests."""
from pathlib import Path

source = Path("apps/android/app/src/main/java/com/trend2/app/MainActivity.kt").read_text(encoding="utf-8")
local_store = Path("apps/android/app/src/main/java/com/trend2/app/LocalFirstStore.kt").read_text(encoding="utf-8")
scanner = Path("apps/android/app/src/main/assets/scanner/trendyol-runner.js").read_text(encoding="utf-8")
worker_source = Path("apps/worker/src/index.js").read_text(encoding="utf-8")
updater = Path("apps/android/app/src/main/java/com/trend2/app/AppUpdater.kt").read_text(encoding="utf-8")
search_policy = Path("apps/android/app/src/main/java/com/trend2/app/SearchUrlPolicy.kt").read_text(encoding="utf-8")
night_script = Path("apps/android/app/src/main/java/com/trend2/app/WebsiteNightModeScript.kt").read_text(encoding="utf-8")
backup_crypto = Path("apps/android/app/src/main/java/com/trend2/app/BackupCrypto.kt").read_text(encoding="utf-8")
link_parser = Path("apps/android/app/src/main/java/com/trend2/app/SavedLinkInputParser.kt").read_text(encoding="utf-8")
miniapp = Path("apps/miniapp/app.js").read_text(encoding="utf-8")
manifest = Path("apps/android/app/src/main/AndroidManifest.xml").read_text(encoding="utf-8")
launcher_icon = Path("apps/android/app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml").read_text(encoding="utf-8")
launcher_foreground = Path("apps/android/app/src/main/res/drawable/trend2_next_icon_foreground.xml").read_text(encoding="utf-8")
launcher_background = Path("apps/android/app/src/main/res/drawable/trend2_next_icon_background.xml").read_text(encoding="utf-8")
build = Path("apps/android/app/build.gradle.kts").read_text(encoding="utf-8")
wrangler = Path("apps/worker/wrangler.toml").read_text(encoding="utf-8")
checks = {
    "remote_settings_are_parsed_without_local_override": "profileFromJson(array.getJSONObject(i), null)" in source,
    "local_settings_only_win_when_explicitly_pending": 'getBoolean("${serverProfile.id}.pendingSync", false)' in source,
    "pending_local_values_are_the_only_values_uploaded": 'serverProfile.copy(settingsJson = localJson)' in source,
    "api_redirects_are_disabled": "instanceFollowRedirects = false" in source and "API_REDIRECT_BLOCKED" in source,
    "api_origin_must_be_https_root_without_query": "uri.scheme == \"https\"" in source and "uri.query == null" in source,
    "native_back_returns_to_previous_web_page": "BackHandler(enabled = webView?.canGoBack() == true)" in source,
    "desktop_viewport_matches_trend2_1280_layout": "width=1280, initial-scale=" in source and "desktopViewportScript()" in source,
    "desktop_mode_avoids_overview_double_scaling": "settings.loadWithOverviewMode = false" in source,
    "pairing_feedback_is_visible_inside_pairing_sheet": "statusMessage = pairingMessage" in source and "busy = pairingBusy" in source and "فشل الاقتران أو مزامنة المتاجر" in source and "onRetrySync" in source,
    "android_scan_button_starts_visible_trendyol_runner": "window.Trend2TrendyolScanner.start" in source and '"/api/v1/scans/trendyol/batches"' in source and "/api/v1/scans/trendyol/batches" in worker_source,
    "android_scanner_asset_is_loaded_into_trendyol_webview": 'context.assets.open("scanner/trendyol-runner.js")' in source and "view?.evaluateJavascript(scannerScript, null)" in source,
    "android_scanner_requires_visible_trendyol_page_and_stops_on_challenges": "document.visibilityState !== 'visible'" in scanner and "challengeDetected()" in scanner and "PAGE_HIDDEN" in scanner,
    "android_scanner_has_no_total_product_cap_but_keeps_page_time_guards": "state.steps >= state.maxScrollSteps" in scanner and "Math.min(10,maxSteps)" in scanner and "Math.min(120000,duration)" in scanner and "state.maxProducts" not in scanner and 'put("maxProducts", 100)' not in source,
    "android_scanner_deduplicates_product_anchors_and_finds_fallback_cards": "var uniqueAnchors = new Map()" in scanner and "function findProductCard(anchor, expectedId)" in scanner and "uniqueProductIds(node)" in scanner,
    "android_scanner_retries_lazy_loaded_cards_with_bounded_backoff": "state.nextAttemptAt" in scanner and "attemptNo < 5" in scanner and "state.discoveredAt" in scanner,
    "android_scanner_uses_currency_bearing_fallback_price_nodes": "function fallbackPriceCandidates(card)" in scanner and "PRICE_NOT_FOUND" in scanner,
    "android_scanner_pauses_instead_of_terminating_when_webview_is_hidden": "enterPause(run,'PAGE_HIDDEN')" in scanner and "tryResume(run)" in scanner and "stop('PAGE_HIDDEN')" not in scanner and "state.reason='PAGE_HIDDEN'; break" not in scanner,
    "android_scanner_excludes_hidden_interval_from_session_and_retry_clocks": "state.startedAt += pausedFor" in scanner and "state.discoveredAt.set(id,seenAt + pausedFor)" in scanner and "state.nextAttemptAt.set(id,retryAt + pausedFor)" in scanner,
    "android_scanner_uses_explicit_trendyol_card_and_price_selectors": all(value in scanner for value in ("p-card-chldrn-cntnr", "p-card-wrppr", "prdct-desc-cntnr-name", ".prc-dsc", ".prc-org")) and "ids.indexOf(expectedId) < 0" in scanner,
    "android_scanner_uses_outer_product_wrapper_for_sibling_discount_badges": "if (productWrapper) return node" in scanner and "p-card-wrppr" in scanner and "p-card-chldrn-cntnr" in scanner,
    "android_scanner_reads_discount_badge_text_attributes_and_generated_content": "function badgeNodeText(node)" in scanner and "data-discount-percentage" in scanner and "window.getComputedStyle(node,pseudo)" in scanner and "parseBadge(text)" in scanner,
    "android_dashboard_has_saved_link_cycle_on_control_and_collapsed_panel": "startSavedLinkCycle()" in source and "Icons.Default.PlayArrow" in source and "if (!expanded)" in source and "بدء دورة الروابط المحفوظة" in source,
    "android_dashboard_scale_is_persisted_synced_and_applied": 'putFloat("uiScalePercent", panelUiScalePercent)' in source and 'put("panelUiScalePercent", panelUiScalePercent.toInt()' in source and "panelUiScalePercent" in source and "density.density * panelUiScale" in source,
    "android_scanner_filters_inclusively_by_selected_minimum_discount": "minimumDiscountPercent:Math.max(0,Math.min(100" in scanner and "n <= 100" in scanner and "filterPercent < state.minimumDiscountPercent" in scanner and "thresholdMatched:state.thresholdMatched" in scanner and "belowThreshold:state.belowThreshold" in scanner,
    "android_scanner_discount_threshold_has_runtime_fixtures_for_70_through_100": "accepts every Trendyol discount from the configured minimum through 100 percent" in Path("packages/core/test/trendyol-runner-runtime.test.js").read_text(encoding="utf-8") and "const at100=await scan(100)" in Path("packages/core/test/trendyol-runner-runtime.test.js").read_text(encoding="utf-8"),

    "android_progress_ui_explains_hidden_page_pause_and_auto_resume": "PAGE_HIDDEN" in source and "سيستأنف تلقائيًا عند العودة إلى التطبيق" in source and "لا يجري فحص في الخلفية" in source,
    "android_scanner_preserves_unacknowledged_batches": "var batch = buffer.slice(0,10)" in scanner and "buffer.splice(0,batch.length)" in scanner and "state.reason = 'BATCH_UPLOAD_FAILED'" in scanner,
    "android_scanner_emits_bounded_failure_examples_and_counters": "unresolvedSamples" in scanner and "cardNotFound" in scanner and "priceNotFound" in scanner and "duplicateAnchors" in scanner,
    "android_scanner_drains_pending_extraction_retries_before_budget_exit": "var pendingRetry = pendingRetryCount(state)" in scanner and "if (pendingRetry > 0" in scanner and "await delay(180)" in scanner and "state.attempted++" in scanner,
    "android_scanner_does_not_confirm_page_end_while_retries_are_pending": "pendingRetryCount(state) === 0" in scanner,
    "android_scanner_progress_reports_attempted_pending_and_failure_reason": "attempted:state.attempted" in scanner and "pendingRetry:pendingRetryCount(state)" in scanner and "lastFailureReason:state.lastFailureReason" in scanner,
    "worker_persists_diagnostic_events_when_all_products_are_rejected": "trendyol.visible_batch.no_products_saved" in worker_source and "parseDiagnostics" in worker_source and "rejected.slice(0, 25)" in worker_source,
    "android_hunter_ui_displays_extracted_and_failed_product_counts": '"cardNotFound"' in source and '"priceNotFound"' in source and '"uploadFailed"' in source,
    "android_root_font_scale_is_compacted": "fontScale = (baseDensity.fontScale * 0.92f)" in source,
    "android_posts_structured_scan_diagnostics_to_worker": '.put("diagnostics",JSONObject()' in source and '.put("cardNotFound"' in source and '.put("uploadFailed"' in source and '.put("serverStored"' in source,
    "android_local_scan_outbox_has_no_ten_batch_cap_but_is_byte_bounded": "MAX_PENDING_SCAN_QUEUE_BYTES = 8 * 1024 * 1024" in local_store and "LOCAL_SCAN_QUEUE_STORAGE_LIMIT" in local_store and "batches.length() < 10" not in local_store,
    "android_local_backup_validates_pending_batches_by_bytes_not_count": "LOCAL_BACKUP_PENDING_QUEUE_TOO_LARGE" in local_store and "batches.length() <= 10" not in local_store and "LOCAL_BACKUP_PENDING_BATCHES_INVALID" in local_store,
    "android_archives_server_rejected_scan_products_locally": "markBatchRejected" in local_store and "rejected_scan_batches" in local_store and "rejectedBatches" in local_store and '"localRejected"' in source,
    "android_scanner_separates_local_and_server_product_counts": 'put("stored", storedLocal)' in source and 'put("serverStored", serverStored)' in source and "state.serverStored" in scanner,
    "android_scanner_uses_one_batch_of_ten_and_waits_for_ack": "buffer.length >= 10" in scanner and "ackBatch:ackBatch" in scanner and "NATIVE_BATCH_ACK_TIMEOUT" in scanner,
    "scanner_pause_resume_is_cooperative_and_stop_unblocks": "function pause()" in scanner and "function resume()" in scanner and "state.resumeWaiter" in scanner and "pause:pause,resume:resume" in scanner,
    "android_scanner_bridge_is_size_and_backpressure_bounded": "payload.length > 32 * 1024" in source and "pendingScannerUploads.incrementAndGet() > 1" in source and "addJavascriptInterface(scannerBridge" in source,
    "android_scanner_stops_on_navigation_and_store_throttling": "PAGE_NAVIGATED" in source and "onReceivedHttpError" in source and "status == 403 || status == 429 || status == 503" in source,
    "android_pairing_persists_token_before_optional_catalog_sync": "checkWorkerHealth(normalizedBase)" in source and source.index("enrollDevice(normalizedBase, code)") < source.index("DeviceTokenVault(context).save(token)") < source.index("fetchRemoteStores(normalizedBase, token)"),
    "android_pairing_sync_retry_uses_saved_token_not_single_use_code": "onRetrySync" in source and "لا تعِد استخدام رمز الاقتران" in source,
    "android_bulk_links_preflight_store_origin_and_secure_scheme": "val allowedHosts = targetStore.origins.mapNotNull" in source and "SearchUrlPolicy.validate(targetStoreId, rawUrl, allowedHosts)" in source and 'else -> "https://$value"' in search_policy and 'scheme == "https" || scheme == "http"' in search_policy and "uri.userInfo == null" in search_policy,
    "android_bulk_links_report_save_and_refresh_failures_separately": "localFirstStore.addLink(targetStoreId, normalized, label, allowedHosts)" in source and "linksBusy = false" in source and "ينتظر المزامنة" in source,
    "android_bulk_links_retain_failed_urls_and_matching_labels_after_partial_save": "val failedEntries = mutableListOf<Pair<Int, String>>()" in source and "failedEntries += originalLine to rawUrl" in source and 'failedEntries.joinToString("\\n") { it.second }' in source and "labelLines.getOrNull(line)" in source,
    "android_bulk_links_keep_original_line_indexes_for_labels_and_errors": "SavedLinkInputParser.parse(bulkLinkUrls, bulkLinkLabels)" in source and "val originalLine = entry.lineIndex" in source and "entry.label" in source and "labels.getOrNull(index)" in link_parser and "labelLines.getOrNull(line)" in source,
    "android_pairing_token_vault_reports_durable_write": "fun save(token: String): Boolean" in source and 'putString("token", Base64.encodeToString(combined, Base64.NO_WRAP)).commit()' in source,
    "android_offline_and_server_results_merge_without_duplicates": "mergeLocalPendingListings(remote, local)" in source and "if (id.isNotBlank() && !merged.containsKey(id))" in source,
    "android_offline_scan_results_are_visible_without_server": "loadLocalPendingListings(context, selectedStoreId)" in source and "enabled = true, modifier = Modifier.fillMaxWidth()) { Text(\"تحديث النتائج المحلية / الخادم\") }" in source and "localPending" in source and "pendingBatches(250)" in source,
    "android_pairing_sync_does_not_race_startup_sync": "pairingSyncToken" in source and "deviceToken != pairingSyncToken" in source and "deviceToken == pairingSyncToken" in source,
    "android_links_section_has_explicit_store_picker": 'Text("اختيار المتجر: " + selectedStore.name)' in source and "showStoresSheet = true" in source,
    "android_backup_includes_browser_preferences": '"browserPreferences", browserSnapshot' in source and '"selectedStoreId", selectedStoreId' in source and "BACKUP_BROWSER_SETTINGS_RESTORE_FAILED" in source and "panelDimensionsCustomized = panelSnapshot.optBoolean" in source and "is Double -> edit.putFloat(key, value.toFloat())" in source,
    "android_night_mode_uses_trend2_root_class_without_engine_inversion": "trend2-next-browser-dark" in night_script and "html.$ROOT_CLASS body :is" in night_script and "FORCE_DARK_OFF" in source and "FORCE_DARK_ON" not in source,
    "android_backup_export_has_busy_and_cancel_feedback": "backupBusy" in source and "تم إلغاء اختيار مكان حفظ النسخة" in source and "pendingBackupEnvelope = \"\"" in source,
    "android_image_policy_discloses_unpublished_fetch_worker": 'field.key == "imageAfterMatch"' in source and "عامل جلب الصور غير منشور" in source,
    "store_activation_can_be_saved_before_scan_readiness": "يمكن حفظ تفعيل المتجر كإعداد" in source,
    "renderer_death_recreates_the_webview": "onRenderProcessGone" in source and "webViewGeneration += 1" in source and "key(webViewGeneration)" in source,
    "safe_browsing_enabled": "settings.safeBrowsingEnabled = true" in source,
    "scan_session_budget_is_enforced_on_server_and_deduplicates_batches": "reserveVisibleScanBatch" in worker_source and "SCAN_SESSION_BUDGET_EXCEEDED_OR_CONFLICT" in worker_source,
    "offline_edits_keep_original_base_version": '"${store.id}.pendingBaseVersion"' in source and 'if (!prefs.contains("${store.id}.pendingBaseVersion"))' in source,
    "stale_or_unknown_base_version_becomes_conflict": "!baseVersionKnown || baseVersion != serverProfile.settingsVersion" in source,
    "conflict_does_not_auto_overwrite_server": "conflicts += serverProfile.id" in source and "updateRemoteStoreSettings(base, token, localProfile)" in source,
    "explicit_use_server_resolution_exists": "onUseServer" in source and "saveStoreProfile(context, latest, pendingSync = false)" in source,
    "explicit_force_local_resolution_fetches_latest_version": "onForceLocal" in source and "latest.copy(settingsJson = localCopy.settingsJson)" in source,
    "conflict_state_is_visible_to_user": "تعارض في إصدار الإعدادات" in source and "لم نكتب فوق أي نسخة" in source,
    "app_update_checks_server_manifest": '"/app-updates/android/stable"' in updater and "AppUpdater.check" in source,
    "app_update_requires_same_package": 'manifest.packageName == installedPackage' in updater,
    "app_update_requires_monotonic_version": 'manifest.versionCode > installedVersionCode' in updater,
    "app_update_requires_sha256": 'UPDATE_SHA256_INVALID' in updater and 'UPDATE_SHA256_MISMATCH' in updater,
    "app_update_verifies_apk_package_and_version_before_install": 'getPackageArchiveInfo' in updater and 'UPDATE_APK_PACKAGE_MISMATCH' in updater and 'UPDATE_APK_VERSION_MISMATCH' in updater,
    "app_update_download_is_https_only": 'uri.scheme == "https"' in updater and 'UPDATE_URL_MUST_BE_HTTPS' in updater,
    "app_update_redirects_are_bounded": 'redirects++ < 4' in updater and 'instanceFollowRedirects = false' in updater,
    "app_update_uses_android_package_installer": 'Intent.ACTION_VIEW' in updater and 'application/vnd.android.package-archive' in updater,
    "app_update_uses_file_provider": 'FileProvider.getUriForFile' in updater and 'androidx.core.content.FileProvider' in manifest,
    "app_update_install_permission_is_declared": 'REQUEST_INSTALL_PACKAGES' in manifest,
    "app_update_preserves_application_id": 'applicationId = "com.trend2.app"' in build,
    "android_manifest_uses_adaptive_trend2_launcher_icon": 'android:icon="@mipmap/ic_launcher"' in manifest and 'android:roundIcon="@mipmap/ic_launcher_round"' in manifest and "<adaptive-icon" in launcher_icon,
    "android_launcher_icon_has_trend2_cart_and_discount_art": 'android:strokeColor="#FFFFFF"' in launcher_foreground and 'android:fillColor="#FF8A36"' in launcher_foreground and "trend2_next_icon_background" in launcher_icon and "gradient" in launcher_background,
    "app_update_increments_version_code_by_release_input": 'APP_VERSION_CODE' in build and 'APP_VERSION_NAME' in build,
    "app_update_route_runs_before_static_asset_fallback": '"/app-updates/*"' in wrangler and 'run_worker_first' in wrangler,
    "panel_width_can_shrink_below_legacy_minimum": 'getFloat("widthDp", 320f).coerceIn(190f, 420f)' in source and "minPanelWidthDp = 190f" in source,
    "overlay_panel_has_fixed_persisted_width_and_height": ".width(effectivePanelWidth)" in source and ".height(if (expanded) effectivePanelHeight else 68.dp)" in source and 'putFloat("heightDp", panelHeightDp)' in source,
    "overlay_panel_content_remains_scrollable_inside_resized_bounds": "verticalScroll(rememberScrollState())" in source and 'putFloat("widthDp", panelWidth)' in source,
    "panel_has_bounded_drag_handle": '"⠿"' in source and "detectDragGestures" in source and 'putFloat("leftDp",panelLeftDp)' in source and 'putFloat("topDp",panelTopDp)' in source,
    "panel_font_scale_is_reduced_in_overlay": "LocalDensity provides Density(density.density * panelUiScale, fontScale = density.fontScale * 0.74f)" in source,
    "panel_resizes_from_all_four_corners": all(name in source for name in ("PanelResizeCorner.TOP_START", "PanelResizeCorner.TOP_END", "PanelResizeCorner.BOTTOM_START", "PanelResizeCorner.BOTTOM_END")),
    "panel_options_use_compact_spacing_and_padding": "verticalArrangement = Arrangement.spacedBy(5.dp)" in source and "start = 9.dp" in source and "Column(Modifier.padding(9.dp), verticalArrangement = Arrangement.spacedBy(5.dp))" in source,
    "android_foreground_polls_remote_telegram_commands": '"/api/v1/device/scan/commands"' in source and "Lifecycle.State.STARTED" in source and "delay(12_000)" in source,
    "android_remote_scanner_pause_resume": "dispatchRemoteDeviceCommand" in source and "window.Trend2TrendyolScanner.pause()" in source and "window.Trend2TrendyolScanner.resume()" in source,
    "android_saved_link_cursor_button": '"/api/v1/device/link-cursor/advance"' in source and "linkCursorMessage" in source and "فتح الرابط التالي" in source,
    "android_saved_links_can_start_an_automatic_scan_cycle": "بدء دورة الروابط المحفوظة" in source and 'advanceSavedSearchLink(selectedStore.id, "")' in source and "autoScanAfterNavigation = true" in source and "webView?.loadUrl(target)" in source,
    "android_scan_passes_selected_discount_threshold_to_manual_remote_and_auto_modes": source.count('put("minimumDiscountPercent"') >= 3 and source.count('put("applyDiscountThreshold"') >= 3,
    "android_saved_links_advance_when_normal_page_or_time_scroll_budget_finishes": "mayAdvanceSavedLink" in source and all(reason in source for reason in ("PAGE_END_CONFIRMED", "SCROLL_BUDGET_REACHED", "TIME_BUDGET_REACHED")) and "PRODUCT_BUDGET_REACHED" not in source and 'event.optInt("pendingRetry",0) == 0' in source and "advanceSavedSearchLink(" in source,
    "android_progress_ui_exposes_pending_extraction_retries": "محاولات استخراج " in source and "قيد إعادة المحاولة " in source and "lastFailureReason" in source,
    "android_scan_cycles_next_saved_links_automatically": "PAGE_END_CONFIRMED" in source and "autoScanAfterNavigation" in source and "advanceSavedSearchLink" in source and "cycleMode" in source and "scanIntervalMinutes" in source,
    "android_manual_next_link_advances_from_current_search_url": "val currentPageUrl = withContext(Dispatchers.Main.immediate) { webView?.url ?: currentUrl }" in source and "withContext(Dispatchers.IO) { localFirstStore.advanceLink(selectedStore.id, currentPageUrl) }" in source and "withContext(Dispatchers.Main.immediate) { webView?.loadUrl(target) }" in source,
    "android_local_rejections_are_backed_up": '"rejectedScanBatches"' in local_store and '"rejected_scan_batches"' in local_store and "markBatchRejected" in local_store,
    "panel_resize_handles_do_not_overlap_scroll_content": "top = if (expanded) 30.dp" in source and "bottom = if (expanded) 28.dp" in source,
    "panel_geometry_is_saved_on_every_resize": 'putBoolean("dimensionsCustomized", true)' in source and 'putFloat("leftDp", panelLeftDp)' in source and 'putFloat("topDp", panelTopDp)' in source,
    "panel_dimension_remote_sync_includes_height_and_small_width": 'put("panelWidthDp", panelWidth.toInt().coerceIn(190, 420))' in source and 'put("panelHeightDp", panelHeightDp.toInt().coerceIn(220, 900))' in source,
    "keep_screen_awake_is_persisted_and_applied": 'putBoolean("keep_screen_on", keepScreenOn)' in source and "FLAG_KEEP_SCREEN_ON" in source,
    "desktop_mode_uses_desktop_user_agent_and_wide_viewport": "desktopUserAgent(context)" in source and "settings.useWideViewPort = true" in source and "width=1280, initial-scale=" in source and "settings.loadWithOverviewMode = false" in source,
    "desktop_mode_preference_is_persisted": 'putBoolean("desktop_mode", desktopMode)' in source,
    "top_browser_toolbar_has_address_and_history_controls": "Modifier.align(Alignment.TopCenter)" in source and 'contentDescription = "رجوع"' in source and 'contentDescription = "تقدم"' in source and "عنوان HTTPS" in source,
    "store_list_and_product_image_sections_are_visible": '"stores" ->' in source and '"offers" ->' in source and "fetchRemoteListings" in source,
    "browser_logs_are_persisted_and_bounded": 'putString("browser_events"' in source and "takeLast(100)" in source and "BrowserLogsSheet" in source,
    "android_seven_control_center_tabs_are_present": all(f'"{key}" to "{label}"' in source for key, label in [
        ("control", "التحكم"), ("links", "الروابط"), ("offers", "العروض"),
        ("monitor", "المراقبة"), ("more", "المزيد"), ("backup", "النسخ"), ("stores", "المتاجر")
    ]),
    "android_links_tab_uses_bulk_store_scoped_api": '"/api/v1/stores/$targetStoreId/links"' in source and "val targetStoreId = targetStore.id" in source and "entries.size > 50" in source and "localFirstStore.addLink" in source and "localFirstStore.listLinks" in source,
    "android_links_tab_supports_reorder_toggle_and_delete": "localFirstStore.reorderLinks" in source and "localFirstStore.setLinkEnabled" in source and "localFirstStore.deleteLink" in source and '"/api/v1/links/$remoteId"' in source,
    "android_offers_tab_reads_real_listing_data": "fetchRemoteListings" in source and '"/api/v1/listings?' in source,
    "android_monitor_tab_reads_dashboard_and_events": "fetchDashboardSummary" in source and "fetchServerEvents" in source,
    "android_backup_saf_export_and_import_are_present": "ActivityResultContracts.CreateDocument" in source and "ActivityResultContracts.OpenDocument" in source,
    "android_backup_crypto_uses_tested_module_in_real_ui_path": "BackupCrypto.encrypt" in source and "BackupCrypto.decrypt" in source and "PBKDF2WithHmacSHA256" in backup_crypto and "ITERATIONS = 310_000" in backup_crypto and 'Cipher.getInstance("AES/GCM/NoPadding")' in backup_crypto,
    "android_backup_checks_file_size_and_schema": "BACKUP_FILE_TOO_LARGE" in source and "BACKUP_DATA_INVALID" in source and "8 * 1024 * 1024" in source,
    "android_tab_selection_is_persisted": 'putString("activeTab", selectedPanelTab)' in source,
    "android_tab_data_comes_from_shared_worker": '"/api/v1/dashboard/summary"' in source and '"/api/v1/events?limit=' in source and '"/api/v1/stores/$storeId/links"' in source,
    "website_night_mode_is_persisted_and_applied": 'putBoolean("website_night_mode", websiteNightMode)' in source and "WebSettings.FORCE_DARK_OFF" in source and "WebsiteNightModeScript.build(websiteNightMode)" in source,
    "website_night_mode_root_class_is_idempotent": "style.textContent!==$cssLiteral" in night_script and "root.classList.add(className)" in night_script and "root.classList.remove(className)" in night_script,
    "offline_encrypted_backup_is_enabled_without_pairing": "localFirstStore.exportSnapshot()" in source and "enabled = !backupBusy, modifier = Modifier.fillMaxWidth()" in source,
    "local_backup_restore_succeeds_independently_of_remote_d1": "localFirstStore.restoreSnapshot(localSnapshot)" in source and "remoteRestorePending" in source,
    "pairing_retry_is_not_bound_to_consumed_pair_code": "onRetrySync = { base ->" in source and "val token = deviceToken ?: DeviceTokenVault(context).load()" in source,
    "page_zoom_is_persisted_and_applied_to_document": 'putFloat("page_zoom", pageZoomPercent)' in source and "document.documentElement.style.zoom" in source,
    "product_card_size_is_persisted_and_scoped_to_card_selectors": 'putFloat("card_scale", cardScalePercent)' in source and ".p-card-wrppr" in source,
    "battery_settings_open_android_app_settings_not_fake_background": "Settings.ACTION_APPLICATION_DETAILS_SETTINGS" in source and "الفحص بالخلفية غير متاح" in source,
    "paired_device_preferences_read_and_write_use_worker_revision": '"/api/v1/device/preferences"' in source and "fetchRemoteDevicePreferences" in source and "updateRemoteDevicePreferences" in source,
    "telegram_preferences_can_be_applied_to_android_controls": "applyRemoteDevicePreferences" in source and "putString(\"activeTab\", selectedPanelTab)" in source,
    "android_exposes_explicit_two_way_preference_sync": "تحديث إعدادات Telegram" in source and "مزامنة إلى Telegram" in source,
    "remote_preferences_are_revisioned": "expectedRevision" in source and "devicePreferencesRevision" in source and "DEVICE_PREFERENCES_CONFLICT" in source,
    "remote_preferences_can_select_the_opened_dashboard_tab": 'activePanelTab' in source and '"activePanelTab", selectedPanelTab' in source,
    "android_applies_only_supported_remote_tabs": '"control","links","offers","monitor","more","backup","stores"' in source,

    "remote_panel_position_reset_is_applied_once": "resetPanelPositionAt" in source and "lastRemotePanelResetAt" in source and "panelLeftDp = 12f" in source,
    "remote_panel_dimensions_can_be_explicitly_pulled_without_overwriting_local_resize": "forcePanelDimensions" in source and "panelDimensionsCustomized" in source,

}
failed = [name for name, ok in checks.items() if not ok]
for name, ok in checks.items():
    print(f"{'PASS' if ok else 'FAIL'} {name}")
if failed:
    raise SystemExit(f"ANDROID_STATIC_CONTRACT_FAIL: {', '.join(failed)}")
print(f"ANDROID_STATIC_CONTRACT_PASS: {len(checks)}/{len(checks)}")
