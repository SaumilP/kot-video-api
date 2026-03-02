CREATE TABLE IF NOT EXISTS playback_sessions (
  session_id UUID PRIMARY KEY,
  video_id TEXT NOT NULL,
  user_id TEXT NULL,
  anon_id TEXT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  user_agent TEXT NULL,
  device TEXT NULL,
  ip_hash TEXT NULL,
  CONSTRAINT playback_sessions_actor_chk CHECK ((user_id IS NULL) <> (anon_id IS NULL))
);

CREATE INDEX IF NOT EXISTS idx_playback_sessions_video_id ON playback_sessions (video_id);
CREATE INDEX IF NOT EXISTS idx_playback_sessions_user_created ON playback_sessions (user_id, created_at DESC);

CREATE TABLE IF NOT EXISTS playback_events (
  session_id UUID NOT NULL REFERENCES playback_sessions(session_id) ON DELETE CASCADE,
  event_id UUID NOT NULL,
  video_id TEXT NOT NULL,
  event_type TEXT NOT NULL,
  client_ts TIMESTAMPTZ NOT NULL,
  position_ms BIGINT NOT NULL,
  duration_ms BIGINT NULL,
  bitrate INTEGER NULL,
  buffer_ms INTEGER NULL,
  user_id TEXT NULL,
  anon_id TEXT NULL,
  user_agent TEXT NULL,
  device TEXT NULL,
  ip_hash TEXT NULL,
  received_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  PRIMARY KEY (session_id, event_id),
  CONSTRAINT playback_events_actor_chk CHECK ((user_id IS NULL) <> (anon_id IS NULL))
);

CREATE INDEX IF NOT EXISTS idx_playback_events_session_ts ON playback_events (session_id, client_ts);
CREATE INDEX IF NOT EXISTS idx_playback_events_video_ts ON playback_events (video_id, client_ts);

CREATE TABLE IF NOT EXISTS playback_idempotency (
  idempotency_key TEXT PRIMARY KEY,
  session_id UUID NOT NULL,
  request_hash TEXT NOT NULL,
  inserted_count INTEGER NOT NULL,
  deduped_count INTEGER NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_playback_idempotency_session ON playback_idempotency (session_id, created_at DESC);
