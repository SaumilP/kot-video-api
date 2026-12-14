# kot-video-api 🎬📡

## 📖 Overview
`kot-video-api` is a Kotlin + Spring Boot service that streams video files over HTTP with support for **byte-range (RFC 7233-style) requests**. This enables media players to seek efficiently by requesting only the required portions of a file.

The default branch (`master`) includes:
- **Video streaming** via `GET /videos/{id}` (HTTP Range + conditional request support)
- **Playback tracking** (sessions + event ingestion) backed by **Postgres + Flyway**

The playback tracking work was originally developed on `feature/add-playback-sessions-api` and has since been merged into `master`.

---

## ✨ Features
### Streaming (master)
- **HTTP Range Requests**: supports `Range: bytes=...` for partial content responses.
- **Multi-range Responses**: supports multiple requested ranges (multipart/byteranges).
- **Conditional Requests**:
  - `If-None-Match` (ETag-based)
  - `If-Modified-Since`
  - `If-Match`
  - `If-Unmodified-Since`
- **ETag + caching headers**: sets `ETag`, `Last-Modified`, `Expires`, `Accept-Ranges`.
- **Rate limiting (server-side)**: streams through a Guava `RateLimiter` (currently configured to ~5 Mbps).

### Playback Tracking (master)
- **Playback sessions API**: `POST /playback/sessions` → returns `session_id` (authenticated).
- **Event ingestion API**: `POST /playback/events` supports batched ingestion with validation and dedupe.
- **Persistence**: Postgres tables for sessions/events/idempotency + Flyway migrations.
- **Integration tests**: Testcontainers-based Postgres tests.

See: `docs/PLAYBACK_TRACKING.md`

---

## ✅ Requirements
### For `master`
- **Java 25** (Gradle toolchain)
- **Docker** (required for Testcontainers integration tests)
- **Postgres** (required to run the app with playback tracking enabled; see configuration below)

---

## 🚀 Installation
### 1) Clone
```bash
git clone https://github.com/SaumilP/kotlin-vod-api.git
cd kotlin-vod-api
```

### 2) Configure dependencies
For local dev you’ll typically want a running Postgres instance, or you can set `spring.flyway.enabled=false` and skip playback endpoints.

### 3) Run the app
Using the Gradle wrapper:
```bash
./gradlew bootRun
```

By default the server runs on:
- `server.port=8082`

### Or run with Docker
`compose.yaml` starts Postgres and the API, serving videos from `./media`:
```bash
mkdir -p media && cp /path/to/sample.mp4 media/
docker compose up --build
```
Then open `http://localhost:8082/player/demo.html`.

### Health and metrics
- `GET /actuator/health` (with `/liveness` and `/readiness` probes) and `/actuator/info` are public.
- `GET /actuator/prometheus` needs basic auth. Besides the standard JVM/HTTP/Hikari metrics it exports
  `playback_events_received_total{type=...}`.

---

## 🔧 Configuration
Configuration lives in:
- `src/main/resources/application.properties`

### `video.home`
`video.home` controls the directory where video files are served from:

```properties
video.home=${VIDEO_HOME:./media}
```

Override it with the `VIDEO_HOME` environment variable, e.g. `VIDEO_HOME=/path/to/videos`.

> Note: the `fl` query param is resolved inside `video.home`. Paths that escape the directory (`../`, absolute paths, symlinks pointing elsewhere) or that are not regular files return `404`.

### Database (Postgres)
The app expects a Postgres database (for playback tracking tables + Flyway migrations). Defaults:

```properties
spring.datasource.url=jdbc:postgresql://localhost:5432/kot_video_api
spring.datasource.username=kot_video_api
spring.datasource.password=kot_video_api
```

Recommended overrides (env vars):
- `DB_URL`
- `DB_USER`
- `DB_PASSWORD`

### Flyway
```properties
spring.flyway.enabled=true
spring.flyway.locations=classpath:db/migration
```

### Auth (basic)
Session creation is protected via HTTP Basic auth. Defaults:

```properties
spring.security.user.name=dev
spring.security.user.password=dev
```

Override (env vars):
- `APP_USER`
- `APP_PASSWORD`

### Playback tokens, anonymous sessions and CORS
| Env var | Default | Purpose |
|---|---|---|
| `PLAYBACK_TOKEN_SECRET` | random per start | HMAC key (32+ chars) for the tokens that authorize `POST /playback/events` |
| `PLAYBACK_TOKEN_TTL` | `PT6H` | Token lifetime |
| `PLAYBACK_ANONYMOUS_SESSIONS` | `true` | Enables `POST /playback/sessions/anonymous` for embedded players |
| `CORS_ALLOWED_ORIGINS` | empty (none) | Comma-separated origins allowed to embed the player, e.g. `https://blog.example.com` |
| `PLAYBACK_SESSIONS_PER_MINUTE` | `30` | Anonymous sessions per client address per minute (`0` = off) |
| `PLAYBACK_EVENT_BATCHES_PER_MINUTE` | `120` | Event batches per client address per minute (`0` = off) |
| `VIDEO_MAX_BITRATE_BPS` | `0` | Per-response bandwidth cap in bits per second (`0` = unlimited) |
| `PUBLIC_BASE_URL` | from request | Public address used in oEmbed responses |
| `EMBED_FRAME_ANCESTORS` | `*` | Sites allowed to show `/embed/{id}` in an iframe |

---

## 🛠️ Usage
### Streaming endpoint
#### `GET /videos/{id}`
Streams `<id>.mp4` from `video.home`. Ids are plain names (`A-Z a-z 0-9 _ -`, up to 128 characters), so no paths appear in URLs.

Optional files next to the video:
- `<id>.jpg` / `.png` / `.webp`: poster, served at `GET /videos/{id}/poster`
- `<id>.json`: `{"title": "...", "chapters": [{"t": 0, "label": "Intro"}]}`, used by the embed page

Example (full file):
```bash
curl -v "http://localhost:8082/videos/myvideo"
```

Example (range request for seeking):
```bash
curl -v \
  -H "Range: bytes=0-999999" \
  "http://localhost:8082/videos/myvideo" \
  --output part.bin
```

Example (player-style request):
```bash
curl -v \
  -H "Accept: video/mp4" \
  -H "Range: bytes=2000000-" \
  "http://localhost:8082/videos/myvideo" \
  --output tail.bin
```

#### `GET /videos/start?fl=<filename>` (deprecated)
Streams a file by name, relative to `video.home`. Kept for existing clients; use `/videos/{id}`.

#### Response behaviors
- If the file does not exist: **404**
- If the `Range` header is invalid: **416** with `Content-Range: bytes */<length>`
- For a single satisfiable range: **206 Partial Content**
- For multiple ranges: **206** and `Content-Type: multipart/byteranges; boundary=...`

### Playback tracking endpoints
See `docs/PLAYBACK_TRACKING.md` for full contracts.

---

### Embeddable player
`/player/kin-player.js` is a dependency-free web component that plays from the streaming endpoint, shows buffered, watched and current progress, and reports playback events. It has a full variant for blog posts and a mini variant for websites. Run the app and open `http://localhost:8082/player/demo.html`.

For blogs that only take a link or an iframe, use `/embed/{id}` or the oEmbed endpoint `/oembed?url=...`.

See [docs/EMBEDDABLE_PLAYER.md](docs/EMBEDDABLE_PLAYER.md).

## 📦 Technologies
- Kotlin (JVM)
- Spring Boot (Web, Validation, JDBC, Security)
- Postgres + Flyway
- Gradle (Kotlin DSL)
- Guava (RateLimiter)
- JUnit + Testcontainers

---

## 🗂️ Repository Structure
Detailed structure docs:
- `docs/REPOSITORY_STRUCTURE.md`
- `docs/ARCHITECTURE.md`
- `docs/PLAYBACK_TRACKING.md`

Quick view:
- `build.gradle.kts` — Gradle build (Spring Boot + Kotlin + DB deps)
- `src/main/kotlin/org/sandcastle/apps/KotVideoApiApplication.kt` — Spring Boot entrypoint + `/videos` controller
- `src/main/kotlin/org/sandcastle/apps/MultipartFileSender.kt` — main streaming/range logic
- `src/main/kotlin/org/sandcastle/apps/Range.kt` — byte-range parsing + copy helpers + rate limiting
- `src/main/kotlin/org/sandcastle/apps/HttpUtils.kt` — basic header matching helpers
- `src/main/kotlin/org/sandcastle/apps/playback/**` — playback session + events ingestion
- `src/main/resources/db/migration/**` — Flyway migrations

---

## 🔗 Flow Chart
See architecture diagrams:
- `docs/ARCHITECTURE.md`

---

## 🤝 Contributing
1. Fork the repo
2. Create a feature branch: `git checkout -b feature/my-change`
3. Run tests: `./gradlew test`
4. Open a PR

Guidelines:
- Keep changes focused and well-tested.
- Prefer small, reviewable PRs.

---

## 📄 Documentation
- `docs/ARCHITECTURE.md` — diagrams + component overview
- `docs/REPOSITORY_STRUCTURE.md` — full repo tree with explanations
- `docs/PLAYBACK_TRACKING.md` — playback session/events API + schema details
- `docs/EMBEDDABLE_PLAYER.md` — embeddable progress player (web component)

---

## ❤️ Acknowledgements
- The streaming implementation uses common HTTP range-serving patterns adapted for Kotlin/Spring Boot.
- Guava `RateLimiter` is used to throttle streaming throughput.

---

## 📝 Changelog
This changelog is derived from git history.

- **2024-04-14** — `d4d1a32` — “Functional api”  
  Baseline video streaming API.

- **2026-03-02** — `e5d3143` — “Feature 🏗️ : Add playback APIs”  
  Adds playback tracking APIs + Postgres/Flyway/Testcontainers + build upgrades.

- **2026-03-02** — `7f61299` — “Merge pull request #18 …”  
  Merges the playback tracking branch into `master`.

