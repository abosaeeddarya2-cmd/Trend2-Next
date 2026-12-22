"""Focused contracts for the Trendyol visible scanner and saved-link navigation."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SCANNER = (ROOT / "apps/android/app/src/main/assets/scanner/trendyol-runner.js").read_text(encoding="utf-8")
IMAGE_GATE = (ROOT / "apps/android/app/src/main/assets/scanner/image-gate.js").read_text(encoding="utf-8")
ANDROID = (ROOT / "apps/android/app/src/main/java/com/trend2/app/MainActivity.kt").read_text(encoding="utf-8")

checks = {
    "discount_reader_includes_product_wrapper_attributes": "card.hasAttribute(key)" in SCANNER and "data-discount-percent" in SCANNER,
    "discount_reader_scans_outer_one_product_wrapper": "if (ids.length === 1) fallback = node" in SCANNER and "Stop expanding as soon as a second visible product is part of the subtree" in SCANNER,
    "scanner_ignores_hidden_product_anchors_when_resolving_card_bounds": "link && !isHidden(link)" in SCANNER and "isHidden(anchors[ai])" in SCANNER,
    "scanner_detects_product_anchor_used_as_card_wrapper": "if (root && root.matches && root.matches(PRODUCT_LINK_SELECTOR)) links.push(root)" in SCANNER,
    "scanner_flushes_partial_batch_before_page_scroll": "Flush a small partial batch before the next scroll" in SCANNER and "flushBuffer(buffer,state)" in SCANNER,
    "scanner_records_per_product_card_dom_rejection_diagnostics": "describeCardAncestors(anchor,productId)" in SCANNER and "event('card-rejected',sample)" in SCANNER,
    "discount_reader_covers_title_aria_and_full_card_text": "consider(badgeNodeText(node),semantic)" in SCANNER and "completeText.length <= 420" in SCANNER,
    "discount_reader_handles_visible_text_and_css_badges": "card.innerText || card.textContent" in SCANNER and "window.getComputedStyle(node,pseudo)" in SCANNER,
    "material_percentages_are_not_discount_badges": "NON_DISCOUNT_CONTEXT" in SCANNER and "NON_DISCOUNT_CONTEXT.test(text)" in SCANNER,
    "scanner_has_no_fixed_total_product_cap": "state.steps >= state.maxScrollSteps" in SCANNER and "state.maxProducts" not in SCANNER and "PRODUCT_BUDGET_REACHED" not in SCANNER,
    "scanner_keeps_bounded_per_page_controls": "Math.max(1,Math.min(250,maxSteps))" in SCANNER and "Math.max(10000,Math.min(600000,duration))" in SCANNER,
    "saved_link_cycle_button_is_available_in_control_and_collapsed_header": "startSavedLinkCycle()" in ANDROID and "if (!expanded)" in ANDROID and "Icons.Default.PlayArrow" in ANDROID,
    "panel_density_setting_is_saved_and_synced": 'putFloat("uiScalePercent", panelUiScalePercent)' in ANDROID and '"panelUiScalePercent"' in ANDROID,
    "minimum_discount_filter_is_inclusive": "filterPercent < state.minimumDiscountPercent" in SCANNER,
    "saved_link_auto_scan_uses_selected_discount_threshold": 'put("minimumDiscountPercent"' in ANDROID and 'put("applyDiscountThreshold"' in ANDROID,
    "saved_link_navigation_has_a_start_watchdog": "armAutoScanWatchdog" in ANDROID and "20_000L" in ANDROID,
    "saved_link_load_waits_for_page_finish_then_starts_scanner": "autoScanStartInFlight = true" in ANDROID and "تم تحميل رابط البحث المحفوظ" in ANDROID and "Trend2TrendyolScanner.start(JSON.parse(" in ANDROID,
    "scanner_busy_is_set_before_auto_scan_batches_can_arrive": ANDROID.index("scannerBusy = true", ANDROID.index("override fun onPageFinished")) < ANDROID.index("Trend2TrendyolScanner.start(JSON.parse(", ANDROID.index("override fun onPageFinished")),
    "auto_scan_state_is_cleared_on_navigation_errors": "autoScanStartInFlight = false" in ANDROID and "MAIN_FRAME_LOAD_ERROR" in ANDROID,
    "scheduled_readiness_does_not_claim_to_block_manual_scan": "هذه الحالة لا تمنع الفحص اليدوي" in ANDROID,
    "saved_link_advance_requires_confirmed_page_end_and_no_pending_work": 'val mayAdvanceSavedLink = finishReason == "PAGE_END_CONFIRMED"' in ANDROID and "finishReason in setOf(" not in ANDROID and 'event.optInt("pendingRetry",0) == 0' in ANDROID and "uploadMiss == 0" in ANDROID,
    "scanner_emits_per_product_discount_and_price_evidence": "event('product-extracted'" in SCANNER and "referencePriceMinor" in SCANNER and "advertisedDiscountPercent" in SCANNER and "calculatedDiscountPercent" in SCANNER,
    "image_gate_exposes_deferred_sources_without_loading_them": "function getImageSources(image)" in IMAGE_GATE and "getImageSources: getImageSources" in IMAGE_GATE and "imageState.hasSrc" in IMAGE_GATE and "sourceState.hasSrcset" in IMAGE_GATE,
    "scanner_reads_all_deferred_image_gate_sources_before_card_match_release": "imageGate.getImageSources(img)" in SCANNER and "forEach(addImageCandidate)" in SCANNER and "var imageUrls = []" in SCANNER and "releaseCard(result.card,1)" in SCANNER,
    "image_gate_still_defers_actual_network_image_release_until_match": "if (thresholdPassed && state.imageAfterMatch)" in SCANNER and "state.hasSrc) nativeSetAttribute.call(image, 'src', state.src)" in IMAGE_GATE,
    "android_progress_distinguishes_unconfirmed_reference_price": "خصم/سعر مرجعي غير مكتمل" in ANDROID and 'event.optInt("discountUnknown")' in ANDROID,
    "server_rejection_reasons_are_kept_in_structured_batch_diagnostics": 'put("rejectionSummary", rejectionSummary)' in ANDROID and "rejectionSummary:String(outcome.rejectionSummary" in SCANNER,
    "android_diagnostics_persist_structured_runner_events": "recordScannerDiagnostic(event)" in ANDROID and "saveScannerDiagnosticLog" in ANDROID and "scanner_diagnostic_events" in ANDROID,
    "android_diagnostics_copy_and_download_full_json_report": "ClipboardManager" in ANDROID and 'CreateDocument("application/json")' in ANDROID and '.put("scannerEvents", structuredEvents)' in ANDROID,
    "android_webview_console_errors_are_recorded": "onConsoleMessage" in ANDROID and "ConsoleMessage.MessageLevel.ERROR" in ANDROID and "ConsoleMessage.MessageLevel.WARNING" in ANDROID,
}
failed = [name for name, passed in checks.items() if not passed]
for name, passed in checks.items():
    print(("PASS " if passed else "FAIL ") + name)
if failed:
    raise SystemExit("TRENDYOL_SCAN_CONTRACT_FAIL: " + ", ".join(failed))
print(f"TRENDYOL_SCAN_CONTRACT_PASS: {len(checks)}/{len(checks)}")
