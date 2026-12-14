# 📈 Playback Tracking (Sessions + Events)

This document describes the playback tracking APIs and storage model implemented in this repository.

> Historical note: this work originated on `feature/add-playback-sessions-api` and was merged into `master`.

---

## 🎯 Why explicit events?
Inferring watch-time from HTTP Range requests is unreliable (players may prefetch, retry, seek, or buffer aggressively). This module accepts **explicit client-side playback events** to compute:
- watch-time
- completion rate
- engagement and error rates

---

## 🔐 Authentication model
- `POST /playback/sessions` **requires HTTP Basic auth**.
- `POST /playback/sessions/anonymous` needs no credentials. It creates a session with a generated `anon_id`, for players embedded in public pages. Disable it with `PLAYBACK_ANONYMOUS_SESSIONS=false`.
- Both return a short-lived `token` for the session (HMAC-signed, default lifetime 6 hours, key from `PLAYBACK_TOKEN_SECRET`).
- `POST /playback/sessions/anonymous` and `POST /playback/events` are rate limited per client address (defaults: 30 sessions and 120 event batches per minute; `PLAYBACK_SESSIONS_PER_MINUTE`, `PLAYBACK_EVENT_BATCHES_PER_MINUTE`, `0` disables). Over the limit they return `429` with `Retry-After`. Limits are kept in memory per instance.
- `POST /playback/events` requires **either** HTTP Basic auth **or** an `X-Playback-Token` header holding a valid token for the batch's `session_id`; otherwise it returns `401`. The service also validates that:
  - the referenced `session_id` exists
  - the batch `video_id` matches the session `video_id`
  - the event actor (`user_id` or `anon_id`) matches the session actor

Defaults (override in `application.properties` / env vars):
- `APP_USER` / `APP_PASSWORD`

See: `src/main/kotlin/org/sandcastle/apps/SecurityConfig.kt`

---

## 🧱 Database schema (Postgres + Flyway)
Flyway migration:
- `src/main/resources/db/migration/V1__playback_tracking.sql`

Tables:
- `playback_sessions`
  - `session_id` (UUID, PK)
  - `video_id` (TEXT)
  - `user_id` (TEXT, nullable)
  - `anon_id` (TEXT, nullable)
  - XOR constraint: exactly one of `user_id` or `anon_id`
- `playback_events`
  - PK: `(session_id, event_id)` for dedupe
  - `video_id`, `event_type`, `client_ts`, `position_ms`, optional telemetry fields
  - XOR constraint: exactly one of `user_id` or `anon_id`
- `playback_idempotency`
  - `idempotency_key` (TEXT, PK)
  - `request_hash` (TEXT) to detect payload reuse with different content
  - `inserted_count`, `deduped_count` for stable replay responses

---

## 🧩 API: Create a playback session
### `POST /playback/sessions`

Creates a server-side playback session for a specific `video_id`. The returned `session_id` is then used on subsequent event ingestion calls.

#### Request body
```json
{
  "video_id": "video-123",
  "user_agent": "optional UA string",
  "device": "optional device label",
  "ip_hash": "optional pre-hashed IP token"
}
```

#### Response body
```json
{
  "session_id": "b3d6b2a6-2a19-4bf2-8e24-6c9c9a2b7d6a",
  "heartbeat_cadence_seconds": 15,
  "token": "YjNkNmIy...pMDo.Zk3...",
  "token_expires_at": "2026-03-02T02:11:06Z"
}
```

`POST /playback/sessions/anonymous` takes the same body and also returns `"anon_id"`. Events for that session must use this `anon_id` and send the token.

#### Notes
- The controller uses the authenticated principal name as the session `user_id`.
- Heartbeat guidance is returned as **15 seconds**; in practice, clients should send heartbeats every **10–15 seconds**.

#### Example curl (default dev credentials)
```bash
curl -sS -u dev:dev \
  -H "Content-Type: application/json" \
  -d '{"video_id":"video-123","device":"web"}' \
  "http://localhost:8082/playback/sessions"
```

Send events with the returned token (or with `-u dev:dev`):
```bash
curl -sS -H "Content-Type: application/json" -H "X-Playback-Token: <token>" \
  -d @events.json "http://localhost:8082/playback/events"
```

---

## 🧩 API: Ingest playback events (batched)
### `POST /playback/events`

Ingests a batch of playback events. This endpoint supports:
- **Batch payloads** (1..500 events)
- **Idempotency keys** (`idempotency_key`) to make retries safe
- **Event dedupe** by `(session_id, event_id)` primary key

#### Request body
```json
{
  "idempotency_key": "optional-client-generated-key",
  "events": [
    {
      "event_id": "0b7b6e84-efc0-45f2-9c6b-2b0c5d5a9b43",
      "event_type": "play",
      "video_id": "video-123",
      "session_id": "b3d6b2a6-2a19-4bf2-8e24-6c9c9a2b7d6a",
      "user_id": "dev",
      "client_ts": "2026-03-02T20:11:06.000Z",
      "position_ms": 0,
      "duration_ms": 120000,
      "bitrate": 2500000,
      "buffer_ms": 50,
      "user_agent": "optional UA string",
      "device": "optional device label",
      "ip_hash": "optional pre-hashed IP token"
    }
  ]
}
```

#### Response body
```json
{
  "inserted_count": 1,
  "deduped_count": 0,
  "duplicate_batch": false
}
```

If the same `idempotency_key` is replayed with the same payload hash, the response is stable and returns:
```json
{
  "inserted_count": 1,
  "deduped_count": 0,
  "duplicate_batch": true
}
```

---

## 🏷️ Event types
Accepted `event_type` values:
- `play`
- `pause`
- `seek`
- `progress`
- `heartbeat`
- `ended`
- `error`

### Guidance (client-side)
- `play`: user starts/resumes playback
- `pause`: user pauses playback
- `seek`: user jumps to a different time (client should report the *new* `position_ms`)
- `progress`: periodic progress signal (often more frequent than heartbeat)
- `heartbeat`: periodic liveness signal; recommended cadence **10–15s**
- `ended`: playback reached end of content
- `error`: unrecoverable playback error (include best-effort `position_ms`)

---

## ✅ Validation & constraints (what the server enforces)

### Payload limits
- Batch size: **1..500** events (`PlaybackEventsIngestRequest.events`)
- `event_id` must be **unique within the batch**

### Batch consistency rules
- All events must share:
  - the same `session_id`
  - the same `video_id`
  - the same actor (`user_id` for authenticated sessions, or `anon_id` for anonymous sessions)
- You may not mix `user_id` and `anon_id` events inside a single batch.

### Session consistency rules
- `session_id` must exist.
- The batch `video_id` must equal the session’s stored `video_id`.
- The batch actor must equal the session’s stored actor.

### Actor rules
- Exactly one of `user_id` or `anon_id` must be set per event (XOR).
- Current session creation sets `user_id` from auth; anonymous sessions are structurally supported by the schema but not created by `POST /playback/sessions` in the current controller.

See implementation:
- DTO validation: `src/main/kotlin/org/sandcastle/apps/playback/api/dto/PlaybackDtos.kt`
- Service rules: `src/main/kotlin/org/sandcastle/apps/playback/service/PlaybackService.kt`

---

## ♻️ Dedupe & idempotency model

There are two layers:

### 1) Event-level dedupe (database PK)
`playback_events` has a primary key:
- `(session_id, event_id)`

The insert uses:
- `ON CONFLICT (session_id, event_id) DO NOTHING`

So repeated events (same event_id) do not double-count.

### 2) Batch-level idempotency (`idempotency_key`)
If `idempotency_key` is provided:
- The service computes a **SHA-256 request hash** from the batch payload (sorted by `event_id`).
- The first request stores `(idempotency_key, request_hash, inserted_count, deduped_count)`.
- A retry with the same key:
  - **returns the stored counts** and `duplicate_batch=true` if the hash matches
  - returns **409 Conflict** if the key is reused with a different payload

---

## 🧪 Example curl: ingest a heartbeat batch
```bash
SESSION_ID="b3d6b2a6-2a19-4bf2-8e24-6c9c9a2b7d6a"
EVENT_ID="0b7b6e84-efc0-45f2-9c6b-2b0c5d5a9b43"

curl -sS \
  -H "Content-Type: application/json" \
  -d "{
    \"idempotency_key\": \"batch-1\",
    \"events\": [
      {
        \"event_id\": \"${EVENT_ID}\",
        \"event_type\": \"heartbeat\",
        \"video_id\": \"video-123\",
        \"session_id\": \"${SESSION_ID}\",
        \"user_id\": \"dev\",
        \"client_ts\": \"$(date -u +%Y-%m-%dT%H:%M:%SZ)\",
        \"position_ms\": 12345
      }
    ]
  }" \
  "http://localhost:8082/playback/events"
```

---

## 🧯 Common error responses
- **400 Bad Request**
  - invalid batch shape (mixed session_id/video_id/user_id)
  - duplicate `event_id` in batch
  - invalid actor combination (`user_id` + `anon_id`)
- **401 Unauthorized**
  - missing/invalid basic auth for `POST /playback/sessions`
- **403 Forbidden**
  - authenticated user does not match event `user_id` (when auth is present on ingestion request)
- **404 Not Found**
  - unknown `session_id`
- **409 Conflict**
  - `idempotency_key` reused with a different payload

