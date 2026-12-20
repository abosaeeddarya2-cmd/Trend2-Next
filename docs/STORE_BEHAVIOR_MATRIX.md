# Store Behavior Matrix — Trend2 Next

| Store | Profile | Initial readiness | Current executable adapter | Configuration modes | Scanner mode | Approval needed |
|---|---|---|---|---|---|---|
| Trendyol | Built-in | `FIXTURES_REQUIRED` | No production adapter in Next yet | Advertised discount + price history | Disabled | Route/source review, HTML fixtures, parser/evidence corpus, live low-rate validation |
| Amazon Türkiye | Built-in | `SOURCE_APPROVAL_REQUIRED` | No production adapter in Next | Price history (discount config also visible) | Disabled | Exact permitted source, Associates/Creators/mobile policy review, offer identity and live validation |
| Hepsiburada | Built-in | `SOURCE_APPROVAL_REQUIRED` | No production adapter in Next | Both settings modes configurable | Disabled | Approved consumer-price source and route policy; vendor APIs are not assumed consumer APIs |
| Teknosa | Built-in | `SOURCE_APPROVAL_REQUIRED` | No production adapter in Next | Both settings modes configurable | Disabled | Approved source/route and fixture/live checks |
| MediaMarkt Türkiye | Built-in | `SOURCE_APPROVAL_REQUIRED` | No production adapter in Next | Both settings modes configurable | Disabled | Approved source/route, marketplace seller semantics and fixture/live checks |
| Custom profile | User-defined | `BROWSE_ONLY` | None | Both profile modes configurable | Disabled | Adapter package/release, source/route approval, fixtures and E2E |

## Important distinction

`configurationModes` is a settings capability. It does not grant permission or prove that an adapter can scan. `supportedModes` is empty for every store in this baseline. The Worker rejects `scan_start` until readiness is exactly `SCAN_READY`, the store is enabled, and a scan queue is configured.

## Common store controls

- Per-store enabled/disabled state.
- Per-store link list, labels, ordering and cursor (durable implementation still pending).
- Once/continuous cycle mode (domain coordinator model included; server persistence pending).
- Discount percent, price-drop percent and amount, history window.
- Speed level 1–10, cycle interval, max links/pages.
- Seller and condition comparison policies.
- Notifications and quiet hours.
- Product image after-match only.

## Readiness lifecycle

`BROWSE_ONLY → ROUTE_REVIEW_REQUIRED → SOURCE_APPROVAL_REQUIRED → FIXTURES_REQUIRED → INTEGRATION_TEST_REQUIRED → DEVICE_OR_SERVER_E2E_REQUIRED → SCAN_READY`.

Degradation states `PAUSED_BY_POLICY`, `RATE_LIMITED`, and `PARSER_DEGRADED` stop automatic work and require explicit recovery criteria. A user cannot force readiness from the settings screen.
