"""Focused contracts for the Trendyol visible scanner and saved-link navigation."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SCANNER = (ROOT / "apps/android/app/src/main/assets/scanner/trendyol-runner.js").read_text(encoding="utf-8")
IMAGE_GATE = (ROOT / "apps/android/app/src/main/assets/scanner/image-gate.js").read_text(encoding="utf-8")
ANDROID = (ROOT / "apps/android/app/src/main/java/com/trend2/app/MainActivity.kt").read_text(encoding="utf-8")

checks = {
    "discount_reader_includes_product_wrapper_attributes": "card.hasAttribute(key)" in SCANNER and "data-discount-percent" in SCANNER,
    "discount_reader_scans_known_card_boundaries_with_bounded_fallback": "if (ids.length === 1 && ids[0] === expectedId) fallback = node" in SCANNER and "known card/container boundaries" in SCANNER,
    "scanner_skips_hidden_links_before_caching_anchor_nodes": "link && !isHidden(link)" in SCANNER and "if (isHidden(candidateAnchor)) continue" in SCANNER and "state.knownAnchors.has(candidateAnchor)" in SCANNER,
    "scanner_detects_product_anchor_used_as_card_wrapper": "if (root && root.matches && root.matches(PRODUCT_LINK_SELECTOR)) links.push(root)" in SCANNER,
    "scanner_flushes_partial_batch_before_page_scroll": "if (buffer.length && !(await flushBuffer(buffer,state))) break;" in SCANNER and SCANNER.index("if (buffer.length && !(await flushBuffer(buffer,state))) break;") < SCANNER.index("window.scrollBy({top:stepHeight"),
    "scanner_records_per_product_card_dom_rejection_diagnostics": "describeCardAncestors(anchor,productId)" in SCANNER and "event('card-rejected',sample)" in SCANNER,
    "discount_reader_covers_title_aria_and_full_card_text": "consider(badgeNodeText(node),semantic)" in SCANNER and "completeText.length <= 420" in SCANNER,
    "discount_reader_extracts_css_before_and_after_badge_content": "pseudoElementText(node, '::before')" in SCANNER and "pseudoElementText(node, '::after')" in SCANNER and "window.getComputedStyle(node, pseudo)" in SCANNER and "bestAmbiguous" in SCANNER,
    "discount_reader_checks_single_product_campaign_wrappers": "readBadgeInProductScope(card, productId)" in SCANNER and "ids.length === 1 && ids[0] === productId" in SCANNER,
    "material_percentages_are_not_discount_badges": "NON_DISCOUNT_CONTEXT" in SCANNER and "NON_DISCOUNT_CONTEXT.test(text)" in SCANNER,
    "scanner_has_no_fixed_total_product_cap": "state.sessionSteps >= state.maxScrollSteps" in SCANNER and "state.maxProducts" not in SCANNER and "PRODUCT_BUDGET_REACHED" not in SCANNER,
    "scanner_keeps_bounded_per_page_controls": "Math.max(1,Math.min(3000,maxSteps))" in SCANNER and "Math.max(10000,Math.min(1200000,duration))" in SCANNER,
    "background_page_end_waits_for_infinite_scroll_hydration_and_records_evidence": "function pageEndQuietWindowMs(state)" in SCANNER and "state.backgroundMode ? 45000 : 9000" in SCANNER and "page-end-confirmed" in SCANNER and "loadedProductIds:loadedProductIdCount()" in SCANNER,
    "scanner_uses_seller_aware_offer_identity": "function offerScanKey(productUrl)" in SCANNER and "var candidateId = offerScanKey(candidateUrl)" in SCANNER and "offerScanKeyFromItem(item)" in SCANNER and "var extractProductId" in SCANNER,
    "scanner_checkpoint_v4_migrates_v3_without_discarding_progress": "trend2.scan.session.v4:" in SCANNER and "legacyCheckpointStorageKey(raw)" in SCANNER and "version:4" in SCANNER and "localStorage.removeItem(legacyKey)" in SCANNER,
    "scanner_runtime_tests_cover_seller_identity_and_checkpoint_migration": "scans the same product ID separately when seller merchantId differs" in (ROOT / "packages/core/test/trendyol-runner-runtime.test.js").read_text(encoding="utf-8") and "migrates v3 checkpoints into v4 seller-aware keys" in (ROOT / "packages/core/test/trendyol-runner-runtime.test.js").read_text(encoding="utf-8"),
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
    "scanner_keeps_dom_image_urls_with_deferred_image_gate_sources": "var imageUrls = []" in SCANNER and "data-zoom-image" in SCANNER and "data-srcset" in SCANNER and "['currentSrc','src']" in SCANNER and "getImageSources(img)" in SCANNER and "releaseCard" not in SCANNER,
    "scanner_never_releases_product_images_inside_webview": "releaseCard" not in SCANNER and "releasedImages" not in SCANNER and "getImageSources(img)" in SCANNER,
    "fallback_price_uses_lower_median_not_smallest_fragment": "lower median" in SCANNER and "Math.floor((sorted.length - 1) / 2)" in SCANNER and "priceCandidates" in SCANNER,
    "discount_badge_is_rejected_when_it_conflicts_with_price_pair": "badgePriceMismatch" in SCANNER and "Math.abs(badgePercent - pairPercent) > 1" in SCANNER,
    "ambiguous_percentages_are_not_discount_badges": "values.size !== 1" in SCANNER and "bestAmbiguous ? null : best" in SCANNER,
    "scanner_reuses_seen_anchors_and_yields_to_webview": "state.knownAnchors.has(candidateAnchor)" in SCANNER and "state.anchorById" in SCANNER and "processedThisStep % 8 === 0" in SCANNER,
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
