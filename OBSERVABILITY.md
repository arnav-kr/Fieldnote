# Observability (wHACKiest Brownie Challenge 3)

Fieldnote has a live monitoring dashboard. It counts two kinds of real traffic:

- **Gateway requests.** Every HTTP request handled by the remote MCP gateway (`gateway/server.mjs`) goes through timing middleware (`gateway/metrics.mjs`), which records the route, status, duration and device.
- **App actions.** The Android app times its own operations (`Telemetry.kt`) and sends them to `POST /v1/events`. These are Momo replies, every AI call (per provider), model discovery, Sync, every screen or tab open (time to the first drawn frame), AI-sharing changes and local MCP requests. Only action names, durations, status codes and a random install ID are sent, never messages or health data.

Nothing is simulated or hard-coded. With no traffic, every number on the dashboard reads 0.

| Metric | How it's worked out |
| --- | --- |
| Requests per minute | Requests in the last 60 s, plus a per-minute chart for the last 30 minutes |
| Failed requests / error rate | Status 4xx/5xx, or an app action that reported failure. Shown as the total and the last-5-minute rate |
| Average / P95 / P99 latency | Last 5 minutes, nearest-rank percentiles (tested in `gateway/observe.test.mjs`) |
| Active devices | Distinct devices seen in the last 5 minutes (app install ID, `x-device-id`, or a hash of IP + user agent) |
| By action | Requests, failures, average and P95 for each endpoint or app action |
| Activity | The last 60 requests, live |

## Run it

```bash
node gateway/observe.mjs            # http://127.0.0.1:8790/dashboard  (PORT=..., HOST=0.0.0.0 to listen on the LAN)
```

| Path | What it is |
| --- | --- |
| `/dashboard` | Live dashboard, updated by server-sent events (`/api/stream`). Uses the app's palette (FieldTokens.kt, light and dark), its DM Sans font and Momo |
| `/metrics` | Prometheus text format (`fieldnote_requests_total`, `fieldnote_request_errors_total`, `fieldnote_latency_ms{stat="p95"}`, `fieldnote_active_devices`, per-endpoint series) |
| `/api/stats` | The same numbers as JSON |
| `/v1/events` | App telemetry intake: `{"device":"fn-…","events":[{"action":"momo.reply","ms":812,"ok":true,"status":200}]}` |
| anything else | The real Fieldnote gateway (`/mcp`, `/phone/poll`, `/phone/reply`, `/.well-known/oauth-protected-resource/mcp`) |

Gateway settings are the same environment variables as `gateway/README.md`. If `OAUTH_INTROSPECTION_URL` isn't set, the gateway accepts one assistant token from `ASSISTANT_TOKEN`. `PHONE_KEY` is the phone pairing secret. Set `INGEST_KEY` to require an `x-fieldnote-key` header on `/v1/events`.

To make it public for judges, put a tunnel in front of it, for example `cloudflared tunnel --url http://127.0.0.1:8790`. Then restart with `PUBLIC_ORIGIN=<the https URL>` so the gateway's origin check matches.

## Point the app at it

In the app, open **Settings → Monitoring** and enter the collector URL, then tap **Send test event**.

- **Public tunnel:** `https://<tunnel>.trycloudflare.com`
- **Phone on USB, no tunnel:** run `adb reverse tcp:8790 tcp:8790` and use `http://127.0.0.1:8790`. Cleartext is only allowed to 127.0.0.1.

Leave the field blank to turn monitoring off. Events are sent off the main thread in small batches and are dropped quietly if the collector can't be reached.

## 5-action demo for the judges

Open the dashboard on a laptop next to the phone. Each action shows up in **Activity** within about a second.

| # | Do this in the app | What moves on the dashboard |
| --- | --- | --- |
| 1 | Switch tabs: Today → Twin → Discover → You | `app:screen.*` rows. Requests/min goes up, the phone appears under **Devices**, and Active devices goes up by 1 |
| 2 | Open **Momo** and ask "How did I sleep this week?" | `app:momo.reply` and `app:ai.chat` (for example GROQ or GEMINI) with the real AI latency. Average and P95 go up |
| 3 | Pull to refresh / tap **Sync** | `app:sync` with how long Health Connect and the other sources took |
| 4 | Settings → How Momo answers → change **What Momo's AI can see** | `app:settings.ai_sharing` with the new level |
| 5 | Settings → How Momo answers → enter a wrong API key → **Save and test** | `app:ai.chat` **401** in red. Failed requests and Error rate go up |

No phone? The **Try it** buttons on the dashboard send real requests through the gateway: metadata gives 200, MCP without a grant gives 401, and a missing page gives 404. You can also use curl:

```bash
U=https://<dashboard-host>
curl $U/.well-known/oauth-protected-resource/mcp               # 200
curl -X POST $U/mcp -d '{}'                                     # 401 (failed request)
curl -X POST $U/nope                                            # 404 (failed request)
curl -X POST $U/v1/events -H 'Content-Type: application/json' \
  -d '{"device":"judge-laptop","events":[{"action":"demo.check","ms":120,"ok":true,"status":200}]}'   # new device
curl $U/metrics                                                 # Prometheus
```

## Tests

`node --test gateway/` covers the percentile maths, the rolling windows, error rate, active devices, batch validation, and gateway plus app traffic reaching `/api/stats`, `/metrics` and the dashboard. `./gradlew testDebugUnitTest` includes `TelemetryTest`.
