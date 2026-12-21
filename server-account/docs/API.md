# HTTP contract • version 1

Start with examples.json for a chronological capture. openapi.json describes the routes. Import Chordly.postman_collection.json and set base, code and a temporary membership token locally. Do not sync credentials. Defaults below assume local testing. For public use substitute the chosen HTTPS origin.

```sh
base=http://127.0.0.1:8787
curl -sS "$base/healthz"
curl -sS -H 'Content-Type: application/json' -d '{"userId":"guest-a","deviceId":"phone-a","displayName":"Alex"}' "$base/api/parties"
curl -sS -H 'Content-Type: application/json' -d '{"id":"e6fdc68f-2957-419b-a15e-8c3ace518576","platform":"android","open":true}' "$base/api/presence"
curl -sS "$base/api/models/manifest"
```

Party requests and responses use JSON. History snapshots use binary envelopes. Send exactly one object per body, maximum 16 KiB. Times ending Ms and serverMs are integer milliseconds. Party anchors use server time. Use a 5 second client timeout for metadata, 10 seconds for handshakes and longer for file transfers. Retry safe reads with backoff and jitter. Do not replay creates or queue mutations automatically. A token is scoped to one membership, supplied by Authorization with the Bearer scheme. No credentials in query strings.

| Method and route | Request and outcome |
|---|---|
| GET / | Download site. Explicit Accept application/json requests retain the original summary. |
| GET /api/status | Service identifier, parties, members and serverMs |
| GET /api/v1/android | Status ready, checking, pending or unavailable. See DOWNLOADS.md for release selection. |
| GET /healthz and /api/time | 200 with serverMs, health also has ok=true |
| POST /api/parties | Identity body. 201 returns code, token, you and party. Two creates per IP per minute by default. |
| GET /api/parties/{code}/preview | 200 public hostName, memberCount, maxMembers, isFull, code and display names, avatar URLs and host flags. |
| POST /api/parties/{code}/join | Identity body, plus prior Bearer token when reclaiming the same device. 200 same shape as create. |
| GET /api/parties/{code} | Member Bearer. 200 directly returns the party object. |
| POST /api/parties/{code}/leave | Member Bearer, no body. 200 ok=true, slot released and host transferred if needed. |
| POST /api/parties/{code}/close | Host Bearer, no body. 200 ok=true, sockets closed and room dropped. |
| GET /invite/{code} and /invite/{code}/qr.png | Public HTML and PNG. Invalid or inactive codes show an error. QR uses HTTPS if configured, otherwise the app scheme. |
| GET /.well-known/assetlinks.json | Empty list until a production signing SHA-256 is configured. |
| POST /api/presence | UUID id, platform android and boolean open. 200 ok=true and intervalSec. Opening refreshes membership, closing removes it. 20 pings per IP per minute. Server counts installations, including potentially spoofed IDs. |
| GET /api/stats/live | online, android, pc, browser, activeParties, partyMembers and updatedAt in ms. Presence snapshot refreshes every 15 seconds, updatedAt starts at zero. A cache may retain it another 15 seconds. |
| GET /api/stats/live/badge.svg | SVG count. |
| GET /api/models or /api/models/manifest | version and models array with id, name, filename, exact size in bytes, sha256, version, available and downloadUrl. |
| GET /api/models/{id} | One model. IDs are beat, vocals and stems. |
| GET /api/models/{id}/download | 307 to configured storage at /v1/{filename} or the pinned GitHub release when enabled. No authorization header. Range, ETag and 206 responses come from storage. Availability means configuration exists, not a live object check. |
| GET /api/v2/lyrics | Requires videoId, title, artist and duration (seconds). Returns success, source, syncType (WORD, LINE or PLAIN) and data[0]. Word results include lines with text, startMs, endMs and optional words of the same shape. Video fallback may use richSyncLyrics. |
| GET /api/v1/lyrics/{video} | 11-character video ID. Disabled by default. Successful provider JSON is passed through with success and data. Each item may carry duration in seconds, richSyncLyrics, syncedLyrics and plainLyrics. No fallback music service is contacted here. |
| GET /admin and /admin/metrics | Disabled by default. HTML login shell, then administrator Bearer for aggregate JSON. No cookie. |

Identity requires nonempty userId and deviceId up to 128 UTF-8 bytes and displayName up to 80. avatarUrl may be absent, null or an HTTP(S) URL up to 1000 bytes. Creation optionally accepts maxMembers 2–10 and autoplayEnabled. Defaults are five slots and the original playback defaults. Member snapshots contain memberId, userId, displayName, nullable avatarUrl, isHost, connected, joinedAtMs and lastSeenMs. The device ID and private tokens stay out of member lists. Party fields appear in WEBSOCKET.md.

Dashboard fields include version, uptimeSec, android, parties, members, sockets, heapMiB, cpuSec (cumulative process CPU), requests, errors, meanMs, redirects, lyrics, hitPercent, driftReports and goroutines. Errors include early HTTP rejections. The counters object groups errors by route family and status, Android heartbeats and successful v2 lyric formats. The providers object includes lastStatus, calls, errors, cooldownSec and meanMs. Refreshing the page clears the token and chart. Rates use differences between consecutive samples. Redirects count requests, not completed downloads.

## Errors and recovery

JSON errors use error and message. Handshake failures, default mux errors and missing images may be plain text. The general budget is 180 requests per IP per minute plus separate presence limits. Sixty-four non-WS requests can run concurrently. Shared mobile networks can hit limits sooner.

- 400 invalid_video or invalid invitation. Correct the input.
- 401 unauthorized, bad_token or rejoin_denied. Discard stale local authorization and check membership. Do not create an automatic loop.
- 403 origin_not_allowed or host_required. Check origin or role.
- 404 no_such_party, unknown_model, lyrics_unavailable or disabled admin route. End the invite or try the next provider.
- 409 party_full. Wait for a slot.
- 413 request_too_large. Reduce the payload.
- 422 invalid_json, validation_error, invalid_id, invalid_platform or invalid_open. Correct the payload.
- 429 rate_limited. Pause for the next minute.
- 500 server_error, 502 lyrics_unavailable, 503 disabled, unavailable, busy, shutdown, capacity, code_exhausted or server_full. Keep playback local. Retry only transient reads with backoff. A disabled feature needs operator configuration.

## Optional recent-track backups

See [HISTORY.md](HISTORY.md) for GET, PUT and DELETE on `/api/v1/history`. These operations require a separate random backup key. The server defaults to disabled for this route. The earlier benchmarks and API examples cover the original party service only.
