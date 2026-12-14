# Embeddable progress player (`<kin-player>`)

A small, dependency-free web component that plays video from this service and shows **real** progress.
It lives in `src/main/resources/static/player/` and is served by the app at `/player/kin-player.js`
(demo: `/player/demo.html`).

```html
<script type="module" src="/player/kin-player.js"></script>

<!-- full player for a blog post -->
<kin-player sticky src="/videos/intro" poster="/videos/intro/poster" title="Intro"
  video-id="intro" events-url="/playback/events" session-url="/playback/sessions/anonymous"
  chapters='[{"t":0,"label":"Welcome"},{"t":42,"label":"Highlights"}]'></kin-player>

<!-- compact player for a website -->
<kin-player variant="mini" src="/videos/intro" title="Intro"></kin-player>
```

## What the progress bar shows

| Layer | Source |
|---|---|
| Buffered (light) | `video.buffered`, filled by the HTTP Range responses of `GET /videos/{id}` |
| Watched (soft accent) | Merged time ranges the viewer actually played. Seeks and stalls are not counted |
| Position (accent) | `currentTime` |
| Chapter ticks and hover label | `chapters` attribute |

The "% watched" label is watched seconds divided by duration, so skipping to the end does not count as finishing.

## Features

- Two variants: `full` (default, 16:9 with auto-hiding controls) and `mini` (a 56 px bar with thumbnail, play button and progress).
- `sticky`: the full player docks to a corner while playing when scrolled out of view.
- Lazy loading: nothing is requested until the player is near the viewport, then only metadata.
- Resume: position and watched ranges are stored per video in `localStorage` for 30 days (`resume="off"` disables it).
- Only one player on a page plays at a time.
- Keyboard: Space/K play and pause, arrows seek 5 s or 10 s, Home/End, 0 to 9 jump to 0% to 90%, M mute, F full screen. The bar is an ARIA slider.
- Shadow DOM styles, themed with CSS variables: `--kp-accent`, `--kp-bg`, `--kp-fg`, `--kp-track`, `--kp-buffer`, `--kp-watched`, `--kp-radius`, `--kp-font`.
- DOM events `kp-progress` (about once per second) and `kp-ended`, with `{position, duration, watchedSeconds, watchedPct, watchedRanges}`.

## Attributes

| Attribute | Purpose |
|---|---|
| `src`, `poster`, `title` | Media and label |
| `variant` | `full` or `mini` |
| `chapters` | JSON array of `{ "t": seconds, "label": "..." }` |
| `sticky` | Dock to a corner when scrolled away while playing |
| `resume` | `off` to disable resume |
| `video-id` | `video_id` sent with playback events (defaults to `src`) |
| `events-url` | Batched event ingestion endpoint, normally `/playback/events` |
| `session-url` | Endpoint that creates a session, normally `/playback/sessions/anonymous` |
| `session-id`, `session-token`, `user-id`, `anon-id` | Use a session (and its token) the host page already created instead of `session-url` |

## Playback events

When `events-url` is set, the player sends the events described in [PLAYBACK_TRACKING.md](PLAYBACK_TRACKING.md):

- `play`, `pause`, `seek`, `ended`, `error` are sent immediately.
- `progress` every 5 s and `heartbeat` at the server's `heartbeat_cadence_seconds` (15 s) are batched.
- Each event carries `position_ms`, `duration_ms`, `buffer_ms` (media buffered ahead of the playhead) and `device: "web"`.
- Every request carries the session's token in `X-Playback-Token`, so no credentials are needed in the page.
- Each batch has one `idempotency_key`. A failed batch is retried with the same key, so retries cannot double count.
- Pending events are flushed with `fetch(..., { keepalive: true })` when the page is hidden.

## Embedding on another site

1. Allow the site's origin: `CORS_ALLOWED_ORIGINS=https://blog.example.com` (comma-separated for several).
2. Set a fixed `PLAYBACK_TOKEN_SECRET` (32+ characters) so tokens survive restarts.
3. Use absolute URLs in the embed:

```html
<script type="module" src="https://video.example.com/player/kin-player.js"></script>
<kin-player src="https://video.example.com/videos/intro" video-id="intro"
  session-url="https://video.example.com/playback/sessions/anonymous"
  events-url="https://video.example.com/playback/events"></kin-player>
```

CORS covers `/videos/**`, `/player/**`, `/playback/sessions/anonymous` and `/playback/events`. No cookies are sent cross-origin.

## Embed from a link (iframe and oEmbed)

For blog platforms that take a URL or an iframe rather than scripts:

- `GET /embed/{id}` is a minimal page with the player for an iframe. Add `?variant=mini` for the compact bar.
  It sets `Content-Security-Policy: frame-ancestors` from `EMBED_FRAME_ANCESTORS` (default `*`), and the
  player inside it talks to the service on its own origin, so no CORS setup is needed.
- `GET /oembed?url=<embed or video URL>&format=json` returns an [oEmbed](https://oembed.com) `video` response
  with the iframe HTML, title, size (honours `maxwidth`/`maxheight`, 16:9) and `thumbnail_url` when a poster exists.
  Embed pages advertise it with a `<link rel="alternate" type="application/json+oembed">` discovery tag.
- Set `PUBLIC_BASE_URL` (e.g. `https://video.example.com`) so oEmbed links use the public address behind a proxy.

```html
<iframe src="https://video.example.com/embed/intro" width="640" height="360"
  allow="autoplay; fullscreen; picture-in-picture" allowfullscreen loading="lazy"></iframe>
```
