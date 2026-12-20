# Store Adapter Contract — Version 1

## Required manifest

```json
{
  "schemaVersion": 1,
  "storeId": "example_store",
  "adapterId": "example-store-v1",
  "adapterVersion": "1.0.0",
  "origins": ["https://www.example.com"],
  "allowedRoutes": [{"pathPrefix": "/catalog", "pageType": "search"}],
  "supportedModes": ["price_history_drop"],
  "readiness": "BROWSE_ONLY",
  "resourceBudget": {"maxPagesPerJob": 10, "maxCardsPerPage": 100, "maxRuntimeMs": 30000}
}
```

## Runtime contract

- `classifyUrl(url) -> {pageType, allowed, reason}`
- `discoverListings(page, budget) -> bounded card references`
- `extractEvidence(card) -> RawListingEvidence`
- `healthSnapshot() -> AdapterHealth`
- `pause(reason)`

No adapter may call D1, Telegram, Android bridge, image network, global navigation, or another store's parser. It returns evidence only.

## Normalized evidence

Required: store ID, listing/product ID, title, canonical URL, seller key or explicit UNKNOWN, variant key or explicit UNKNOWN, condition, currency, price basis, current price in minor units, observed timestamp, parser version, evidence hash, and image URL as text only.

For advertised discount mode, include reference price and badge evidence where available. For price history, include offer identity and current confirmed price.

## Failure behavior

Missing values become `UNKNOWN`. Challenge/403/429/markup degradation pauses the adapter and emits health evidence. No CAPTCHA bypass, private undocumented endpoint dependency, hidden DOM cleanup, or forced retry loop is allowed.
