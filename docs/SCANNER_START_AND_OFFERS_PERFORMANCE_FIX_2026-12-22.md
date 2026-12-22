# Scanner startup diagnostics and offers-list performance — 22 Dec 2026

## Evidence from the 0.2.12 diagnostics

- Trendyol logged a React runtime error from retailer-hosted JavaScript. This is not an Android exception in the supplied diagnostic; the app cannot patch Trendyol's remote bundle.
- The log contains repeated retailer ICU, Puzzle, preload and Meta Pixel warnings. Those messages are not, by themselves, evidence that the scanner stopped.
- Hepsiburada logged duplicate engine-start events and zero products after a very short scan. A delayed card-hydration window and selector diagnostics now distinguish “not ready” from a real empty result.
- The supplied diagnostic did not contain the full scanner-event timeline, so it cannot establish one definitive stop cause for every affected run.

## App-side corrections

- Trendyol runner 0.1.9 waits up to the configured initial product-content window. A still-empty page ends with PRODUCT_LIST_NOT_READY and a dedicated diagnostic event rather than being reported as a confirmed page end.
- The saved-link start path arms the scanner watchdog and passes an 18-second initial-content grace period.
- Trendyol scanning has no total-product ceiling. The scan remains bounded by page-scroll and 10-minute time budgets; this is not a 500-product limit.
- Independent local store engines wait up to 15 seconds for cards and report PRODUCT_CARDS_NOT_FOUND with candidate-card and product-link counts.
- The Android WebView tracks one local-store engine injection per navigation to avoid resetting a scanner on duplicate page-finished callbacks.
- Repeated browser warnings are aggregated over a 60-second window; errors remain visible with less repeated noise.

## Offers list

- Six persisted sorting options: price ascending/descending, discount ascending/descending, and discovery time newest/oldest.
- Sorting keys are extracted once per row, with stable tie-breaks and unknown values last.
- Filtering and sorting run on Dispatchers.Default.
- Offer cards are displayed through a bounded LazyColumn and compact 104dp thumbnails to reduce eager composition and image decode pressure.
- Existing pinch zoom is kept.

## Verification

- Source/Node verification, scanner contract checks, Android static contracts, SQLite migration verification, and control-center contracts pass locally in the candidate source.
- This PR update must still pass Android Gradle unit tests, APK assembly, package metadata and APK signature verification in GitHub Actions.
- Physical-device smoothness and live retailer selector acceptance remain outstanding. Newly added retailer engines remain local-only pending source approval.
