# 🔗 Architecture & Flow Charts

This repo contains two main verticals:
1) **Video streaming** (`/videos/{id}`, legacy `/videos/start?fl=`) using HTTP Range + conditional request headers.
2) **Playback tracking** (`/playback/*`) for explicit client-side playback events, persisted to Postgres.

---

## 🎞️ Streaming flow (`GET /videos/{id}`)

### Sequence diagram
```mermaid
sequenceDiagram
  participant Client
  participant VideoResource as /videos/ID
  participant Sender as MultipartFileSender
  participant Range as Range
  participant FS as File System

  Client->>VideoResource: GET /videos/ID
  VideoResource->>Sender: fromPath(resolved file inside video.home)
  Sender->>Sender: validate existence + headers
  Sender->>Sender: parse Range (optional)
  Sender->>Range: copy(input, output, start, length)
  Range->>FS: read bytes
  Range-->>Client: 200 or 206 response bytes
```

### Component responsibilities
- `VideoResource` (`KotVideoApiApplication.kt`)  
  Minimal controller that resolves query param `fl` to a file inside `video.home` (via `MediaPathResolver`), returning 404 for anything outside it.
- `MultipartFileSender`  
  Implements most HTTP semantics (range parsing, conditional headers, response headers, multipart responses).
- `Range`  
  Copies the correct byte windows and throttles throughput using a Guava `RateLimiter`.
- `HttpUtils`  
  Utility functions for matching `Accept` and `If-*` headers.

---

## 📈 Playback tracking flow (`POST /playback/sessions`, `POST /playback/events`)

### Flowchart
```mermaid
flowchart LR
  Client -->|POST /playback/sessions| PlaybackController
  Client -->|POST /playback/events| PlaybackController

  PlaybackController --> PlaybackService

  PlaybackService --> PlaybackSessionRepository
  PlaybackService --> PlaybackEventRepository
  PlaybackService --> PlaybackIdempotencyRepository

  PlaybackSessionRepository --> Postgres[(Postgres)]
  PlaybackEventRepository --> Postgres
  PlaybackIdempotencyRepository --> Postgres

  Flyway[Flyway migrations] --> Postgres
```

### Component responsibilities
- `PlaybackController`
  - Creates sessions (requires auth)
  - Accepts batched event ingestion payloads
- `PlaybackService`
  - Enforces batch rules (single session, single video, unique event_ids)
  - Ensures actor consistency (`user_id` vs `anon_id`)
  - Implements idempotency-key based replay safety (payload hashing + stored response counts)
- Repositories (`JdbcTemplate` / `NamedParameterJdbcTemplate`)
  - Perform inserts/selects against Postgres
  - Use `ON CONFLICT DO NOTHING` for `(session_id, event_id)` dedupe
- Flyway
  - Creates/maintains the playback tracking tables on startup

---

## 🔐 Security overview
Spring Security is configured to:
- Require HTTP Basic auth for `POST /playback/sessions`
- Permit all other endpoints by default

See: `src/main/kotlin/org/sandcastle/apps/SecurityConfig.kt`

---

## 📚 Related docs
- `docs/REPOSITORY_STRUCTURE.md` — full file tree + purpose
- `docs/PLAYBACK_TRACKING.md` — API contracts + schema details

