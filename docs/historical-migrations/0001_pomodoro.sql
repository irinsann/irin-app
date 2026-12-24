CREATE TABLE IF NOT EXISTS pomodoro_settings (
  id INTEGER PRIMARY KEY CHECK(id=1),
  focus_minutes INTEGER NOT NULL DEFAULT 25 CHECK(focus_minutes BETWEEN 1 AND 180),
  short_break_minutes INTEGER NOT NULL DEFAULT 5 CHECK(short_break_minutes BETWEEN 1 AND 180),
  long_break_minutes INTEGER NOT NULL DEFAULT 15 CHECK(long_break_minutes BETWEEN 1 AND 180),
  long_break_interval INTEGER NOT NULL DEFAULT 4 CHECK(long_break_interval BETWEEN 1 AND 20),
  daily_goal_count INTEGER NOT NULL DEFAULT 8 CHECK(daily_goal_count BETWEEN 1 AND 100),
  auto_start_break INTEGER NOT NULL DEFAULT 0 CHECK(auto_start_break IN (0,1)),
  sound_enabled INTEGER NOT NULL DEFAULT 1 CHECK(sound_enabled IN (0,1)),
  updated_at INTEGER NOT NULL
);
INSERT OR IGNORE INTO pomodoro_settings (id,updated_at) VALUES (1,unixepoch()*1000);
CREATE TABLE IF NOT EXISTS pomodoro_sessions (
  id TEXT PRIMARY KEY,
  type TEXT NOT NULL CHECK(type IN ('focus','short_break','long_break')),
  status TEXT NOT NULL CHECK(status IN ('in_progress','completed','aborted')),
  planned_seconds INTEGER NOT NULL CHECK(planned_seconds BETWEEN 1 AND 10800),
  actual_seconds INTEGER NOT NULL DEFAULT 0 CHECK(actual_seconds BETWEEN 0 AND planned_seconds),
  started_at INTEGER NOT NULL,
  ended_at INTEGER,
  local_date TEXT NOT NULL,
  tag TEXT NOT NULL DEFAULT '',
  note TEXT NOT NULL DEFAULT '',
  created_at INTEGER NOT NULL,
  updated_at INTEGER NOT NULL,
  client_updated_at INTEGER NOT NULL,
  CHECK((status='in_progress' AND ended_at IS NULL) OR (status!='in_progress' AND ended_at IS NOT NULL AND ended_at>=started_at))
);
CREATE INDEX IF NOT EXISTS idx_pomodoro_sessions_date ON pomodoro_sessions(local_date,type,status);
CREATE INDEX IF NOT EXISTS idx_pomodoro_sessions_started ON pomodoro_sessions(started_at DESC,id DESC);
CREATE INDEX IF NOT EXISTS idx_pomodoro_sessions_tag ON pomodoro_sessions(tag,local_date);
CREATE TABLE IF NOT EXISTS pomodoro_session_images (
  id TEXT PRIMARY KEY,
  session_id TEXT NOT NULL REFERENCES pomodoro_sessions(id) ON DELETE CASCADE,
  image_md5 TEXT NOT NULL REFERENCES images(md5) ON DELETE CASCADE,
  orig_filename TEXT NOT NULL,
  sha256 TEXT NOT NULL CHECK(length(sha256)=64),
  sort_order INTEGER NOT NULL DEFAULT 0,
  created_at INTEGER NOT NULL,
  UNIQUE(session_id,image_md5)
);
CREATE INDEX IF NOT EXISTS idx_pomodoro_images_session ON pomodoro_session_images(session_id,sort_order);
CREATE INDEX IF NOT EXISTS idx_pomodoro_images_md5 ON pomodoro_session_images(image_md5);
