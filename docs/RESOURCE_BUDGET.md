# Resource Budget — Initial Guardrails

No cloud runner is active in v0.1.0. These are safe starting caps, not measured production capacity.

| Resource | Initial guardrail | Status |
|---|---:|---|
| Links per store | 100 default, 500 hard cap | validated in settings schema |
| Pages per cycle/store | 10 default, 100 hard cap | validated in settings schema |
| WebView simultaneous adapters | 1 | architecture invariant |
| Active page jobs per WebView | 1 | architecture invariant |
| Speed control | 1–10, navigation pace only | setting implemented; effect in scanner pending |
| Per-page parser budget | TBD after adapter PoC | BLOCKED |
| Server browser minutes | 0 until approved runner deployed | NOT RUN |
| Monthly cost ceiling | user deployment decision | OPEN |
| Image bytes/day | TBD; no image worker yet | BLOCKED |
| Outbox batch size | 5 initial test batch | model tests 5+5+2 |

Before enabling a server runner, record page open/parse duration, requests, memory, CPU, browser minutes, 403/429 rates and cost per confirmed offer. Add monthly budget enforcement and stop-on-budget behavior before scheduling.
