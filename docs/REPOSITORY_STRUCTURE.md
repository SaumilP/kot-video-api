# 🗂️ Repository Structure

This document is generated from the tracked file trees of:
- `master`
- `feature/add-playback-sessions-api`

As of the latest merge on `master`, **both branches contain the same set of tracked files** (the feature branch was merged).

---

## 🗂️ `master`

### File tree
```text
.gitignore
README.md
build.gradle.kts
docs/ARCHITECTURE.md
docs/PLAYBACK_TRACKING.md
docs/REPOSITORY_STRUCTURE.md
gradle/wrapper/gradle-wrapper.jar
gradle/wrapper/gradle-wrapper.properties
gradlew
gradlew.bat
settings.gradle.kts
src/main/kotlin/org/sandcastle/apps/HttpUtils.kt
src/main/kotlin/org/sandcastle/apps/KotVideoApiApplication.kt
src/main/kotlin/org/sandcastle/apps/MultipartFileSender.kt
src/main/kotlin/org/sandcastle/apps/Range.kt
src/main/kotlin/org/sandcastle/apps/SecurityConfig.kt
src/main/kotlin/org/sandcastle/apps/playback/api/PlaybackController.kt
src/main/kotlin/org/sandcastle/apps/playback/api/dto/PlaybackDtos.kt
src/main/kotlin/org/sandcastle/apps/playback/repo/PlaybackEventRepository.kt
src/main/kotlin/org/sandcastle/apps/playback/repo/PlaybackIdempotencyRepository.kt
src/main/kotlin/org/sandcastle/apps/playback/repo/PlaybackSessionRepository.kt
src/main/kotlin/org/sandcastle/apps/playback/service/PlaybackService.kt
src/main/resources/application.properties
src/main/resources/db/migration/V1__playback_tracking.sql
src/test/kotlin/org/sandcastle/apps/KotVideoApiApplicationTests.kt
src/test/kotlin/org/sandcastle/apps/PlaybackApiIT.kt
```

### What each part does

#### Root / build
- `.gitignore` — ignores local build output, IDE metadata, etc.
- `build.gradle.kts` — build definition (Spring Boot, Kotlin, Postgres/Flyway, Testcontainers).
- `settings.gradle.kts` — Gradle settings (root project name).
- `gradle/wrapper/gradle-wrapper.properties` — Gradle distribution pin (wrapper downloads this version).
- `gradlew`, `gradlew.bat`, `gradle/wrapper/gradle-wrapper.jar` — Gradle wrapper scripts + bootstrap JAR.

#### Main application (streaming)
- `src/main/kotlin/org/sandcastle/apps/KotVideoApiApplication.kt`
  - Spring Boot entrypoint (`main`)
  - `VideoResource` controller serving `GET /videos/{id}`, `GET /videos/{id}/poster` and legacy `GET /videos/start`
- `src/main/kotlin/org/sandcastle/apps/MultipartFileSender.kt`
  - Core HTTP streaming implementation
  - Parses/validates range headers, emits full or partial responses, supports multi-part ranges
- `src/main/kotlin/org/sandcastle/apps/Range.kt`
  - Byte-range helper + stream copy logic
  - Contains a Guava `RateLimiter` (~5 Mbps) used while streaming
- `src/main/kotlin/org/sandcastle/apps/HttpUtils.kt`
  - Utility helpers for header matching (`Accept`, `If-*` / wildcard matching)

#### Security
- `src/main/kotlin/org/sandcastle/apps/SecurityConfig.kt`
  - Configures Spring Security
  - Protects `POST /playback/sessions` with HTTP Basic auth
  - Leaves other endpoints permitted (the service layer still validates session/user consistency)

#### Playback tracking (sessions + events)
- `src/main/kotlin/org/sandcastle/apps/playback/api/PlaybackController.kt`
  - `POST /playback/sessions` — creates a playback session
  - `POST /playback/events` — ingests batched playback events
- `src/main/kotlin/org/sandcastle/apps/playback/api/dto/PlaybackDtos.kt`
  - Request/response DTOs (snake_case JSON fields)
  - Event types: `play`, `pause`, `seek`, `progress`, `heartbeat`, `ended`, `error`
  - Validation rules (e.g., exactly one of `user_id` or `anon_id`)
- `src/main/kotlin/org/sandcastle/apps/playback/service/PlaybackService.kt`
  - Orchestrates session creation and event ingestion
  - Applies batch constraints, idempotency, and consistency validation
- `src/main/kotlin/org/sandcastle/apps/playback/repo/PlaybackSessionRepository.kt`
  - Inserts and fetches session rows
- `src/main/kotlin/org/sandcastle/apps/playback/repo/PlaybackEventRepository.kt`
  - Batch inserts events with `ON CONFLICT DO NOTHING` for dedupe
- `src/main/kotlin/org/sandcastle/apps/playback/repo/PlaybackIdempotencyRepository.kt`
  - Stores/looks up `idempotency_key` records to make batch ingestion replay-safe

#### Configuration + DB schema
- `src/main/resources/application.properties`
  - Server port + `video.home`
  - Postgres connection settings (env-overridable)
  - Flyway enabled and migration location
  - Basic auth default credentials (env-overridable)
- `src/main/resources/db/migration/V1__playback_tracking.sql`
  - Creates `playback_sessions`, `playback_events`, `playback_idempotency`
  - Adds indices and actor XOR constraints

#### Tests
- `src/test/kotlin/org/sandcastle/apps/KotVideoApiApplicationTests.kt`
  - Bootstraps Spring context with a Testcontainers Postgres datasource
- `src/test/kotlin/org/sandcastle/apps/PlaybackApiIT.kt`
  - End-to-end integration test of session creation (auth) and event ingestion + idempotency

---

## 🗂️ `feature/add-playback-sessions-api`

### File tree
This branch was merged to `master`; the tracked file set matches `master` in this repo snapshot.

See the full tree above under `master`.

