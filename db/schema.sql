-- Irin D1 fresh-install schema. Structure only; no production rows.
-- FTS shadow tables are created by SQLite automatically.

CREATE TABLE accounts (
      id TEXT PRIMARY KEY,
      name TEXT NOT NULL,
      type TEXT NOT NULL DEFAULT 'ewallet',
      icon TEXT NOT NULL DEFAULT '💳',
      color TEXT NOT NULL DEFAULT '#2563eb',
      initial_balance_cents INTEGER NOT NULL DEFAULT 0,
      sort_order INTEGER NOT NULL DEFAULT 0,
      archived INTEGER NOT NULL DEFAULT 0,
      created_at TEXT NOT NULL,
      updated_at TEXT NOT NULL
    );

CREATE TABLE ai_summaries (
  id TEXT PRIMARY KEY,
  period_type TEXT NOT NULL,
  period_key TEXT NOT NULL,
  start_date TEXT NOT NULL,
  end_date TEXT NOT NULL,
  summary_md TEXT NOT NULL,
  highlights_json TEXT,
  entry_count INTEGER NOT NULL DEFAULT 0,
  model TEXT NOT NULL,
  created_at TEXT NOT NULL,
  UNIQUE (period_type, period_key)
);

CREATE TABLE attachments (
      id TEXT PRIMARY KEY,
      entity_type TEXT NOT NULL,
      entity_id TEXT NOT NULL,
      image_kind TEXT NOT NULL DEFAULT 'bill',
      md5 TEXT NOT NULL,
      r2_key TEXT NOT NULL,
      url TEXT NOT NULL,
      mime_type TEXT NOT NULL,
      size INTEGER NOT NULL,
      width INTEGER,
      height INTEGER,
      original_name TEXT NOT NULL DEFAULT '',
      sort_order INTEGER NOT NULL DEFAULT 0,
      created_at TEXT NOT NULL
    );

CREATE TABLE backup_logs (
      id TEXT PRIMARY KEY,
      r2_key TEXT NOT NULL UNIQUE,
      trigger_type TEXT NOT NULL,
      size_bytes INTEGER NOT NULL,
      row_counts_json TEXT NOT NULL,
      created_at TEXT NOT NULL
    );

CREATE TABLE categories (
      id TEXT PRIMARY KEY,
      name TEXT NOT NULL,
      kind TEXT NOT NULL,
      icon TEXT NOT NULL DEFAULT '🧾',
      color TEXT NOT NULL DEFAULT '#64748b',
      sort_order INTEGER NOT NULL DEFAULT 0,
      is_system INTEGER NOT NULL DEFAULT 0,
      archived INTEGER NOT NULL DEFAULT 0,
      created_at TEXT NOT NULL
    );

CREATE TABLE diary_tags (
  name TEXT PRIMARY KEY,
  created_at TEXT NOT NULL
);

CREATE TABLE drive_download_tickets(
 id TEXT PRIMARY KEY, share_id TEXT NOT NULL REFERENCES drive_shares(id) ON DELETE CASCADE,
 session_id TEXT NOT NULL REFERENCES drive_share_sessions(id) ON DELETE CASCADE, node_id TEXT NOT NULL REFERENCES drive_nodes(id) ON DELETE CASCADE,
 expires_at INTEGER NOT NULL, preview INTEGER NOT NULL CHECK(preview IN (0,1))
);

CREATE TABLE drive_nodes (
 id TEXT PRIMARY KEY, parent_id TEXT REFERENCES drive_nodes(id) ON DELETE CASCADE,
 kind TEXT NOT NULL CHECK(kind IN ('folder','file')), name TEXT NOT NULL, object_id TEXT REFERENCES drive_objects(id),
 note TEXT NOT NULL DEFAULT '', tags TEXT NOT NULL DEFAULT '[]', starred INTEGER NOT NULL DEFAULT 0 CHECK(starred IN (0,1)),
 created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL, deleted_at INTEGER,
 CHECK((kind='folder' AND object_id IS NULL) OR (kind='file' AND object_id IS NOT NULL))
);

CREATE TABLE drive_objects (
 id TEXT PRIMARY KEY, r2_key TEXT NOT NULL UNIQUE, size INTEGER NOT NULL CHECK(size>=0), mime TEXT NOT NULL DEFAULT 'application/octet-stream',
 etag TEXT NOT NULL DEFAULT '', state TEXT NOT NULL DEFAULT 'ready' CHECK(state IN ('ready','deleting')),created_at INTEGER NOT NULL
);

CREATE TABLE drive_settings (
 id INTEGER PRIMARY KEY CHECK(id=1), quota_bytes INTEGER NOT NULL DEFAULT 21474836480 CHECK(quota_bytes>=1073741824),
 updated_at INTEGER NOT NULL
);

CREATE TABLE drive_share_attempts(
 id TEXT PRIMARY KEY, window_start INTEGER NOT NULL, attempts INTEGER NOT NULL
);

CREATE TABLE drive_share_sessions(
 id TEXT PRIMARY KEY, share_id TEXT NOT NULL REFERENCES drive_shares(id) ON DELETE CASCADE,expires_at INTEGER NOT NULL
);

CREATE TABLE drive_share_visits(
 id TEXT PRIMARY KEY, share_id TEXT NOT NULL REFERENCES drive_shares(id) ON DELETE CASCADE,
 action TEXT NOT NULL, node_name TEXT NOT NULL DEFAULT '', created_at INTEGER NOT NULL
);

CREATE TABLE drive_shares (
 id TEXT PRIMARY KEY, target_id TEXT NOT NULL REFERENCES drive_nodes(id) ON DELETE CASCADE,
 token TEXT NOT NULL UNIQUE, token_hash TEXT NOT NULL UNIQUE, password_hash TEXT, salt TEXT,
 expires_at INTEGER, revoked_at INTEGER, allow_preview INTEGER NOT NULL DEFAULT 1 CHECK(allow_preview IN (0,1)),
 max_downloads INTEGER, download_count INTEGER NOT NULL DEFAULT 0, created_at INTEGER NOT NULL, last_access_at INTEGER,
 CHECK(max_downloads IS NULL OR max_downloads>0)
);

CREATE TABLE drive_upload_parts (
 upload_id TEXT NOT NULL REFERENCES drive_uploads(id) ON DELETE CASCADE, part_number INTEGER NOT NULL, etag TEXT NOT NULL,size INTEGER NOT NULL,
 PRIMARY KEY(upload_id,part_number)
);

CREATE TABLE drive_uploads (
 id TEXT PRIMARY KEY, parent_id TEXT, name TEXT NOT NULL, mime TEXT NOT NULL, size INTEGER NOT NULL,
 fingerprint TEXT NOT NULL, upload_id TEXT, part_size INTEGER NOT NULL, mode TEXT NOT NULL CHECK(mode IN ('single','multipart')),
 status TEXT NOT NULL DEFAULT 'initializing' CHECK(status IN ('initializing','open','finalizing','done','cancelled')),
 created_at INTEGER NOT NULL,updated_at INTEGER NOT NULL
);

CREATE TABLE entries (
  id TEXT PRIMARY KEY,
  content TEXT NOT NULL,
  entry_date TEXT NOT NULL,
  created_at TEXT NOT NULL,
  updated_at TEXT NOT NULL,
  deleted_at TEXT,
  pinned INTEGER NOT NULL DEFAULT 0,
  embedding_status TEXT NOT NULL DEFAULT 'pending'
, location TEXT, latitude REAL, longitude REAL);

CREATE VIRTUAL TABLE entries_fts USING fts5(
  entry_id UNINDEXED,
  content,
  tokenize = 'unicode61'
);

CREATE TABLE entry_media (
  entry_id TEXT NOT NULL REFERENCES entries(id) ON DELETE CASCADE,
  media_md5 TEXT NOT NULL REFERENCES media(md5) ON DELETE RESTRICT,
  sort_order INTEGER NOT NULL DEFAULT 0,
  PRIMARY KEY (entry_id, media_md5)
);

CREATE TABLE entry_tags (
  entry_id TEXT NOT NULL REFERENCES entries(id) ON DELETE CASCADE,
  tag_name TEXT NOT NULL REFERENCES diary_tags(name) ON DELETE CASCADE,
  PRIMARY KEY (entry_id, tag_name)
);

CREATE TABLE image_tags (
      image_md5 TEXT NOT NULL,
      tag_id INTEGER NOT NULL,
      PRIMARY KEY (image_md5, tag_id),
      FOREIGN KEY (image_md5) REFERENCES images(md5) ON DELETE CASCADE,
      FOREIGN KEY (tag_id) REFERENCES tags(id) ON DELETE CASCADE
    );

CREATE TABLE images (
      md5 TEXT PRIMARY KEY,
      r2_key TEXT NOT NULL UNIQUE,
      ext TEXT NOT NULL,
      original_name TEXT NOT NULL DEFAULT '',
      mime_type TEXT NOT NULL,
      size INTEGER NOT NULL,
      width INTEGER,
      height INTEGER,
      note TEXT NOT NULL DEFAULT '',
      created_at INTEGER NOT NULL
    );

CREATE TABLE installment_schedules (
      id TEXT PRIMARY KEY,
      installment_id TEXT NOT NULL REFERENCES installments(id) ON DELETE CASCADE,
      period_no INTEGER NOT NULL,
      due_month TEXT NOT NULL,
      due_date TEXT NOT NULL,
      principal_cents INTEGER NOT NULL,
      fee_cents INTEGER NOT NULL DEFAULT 0,
      amount_cents INTEGER NOT NULL,
      status TEXT NOT NULL DEFAULT 'pending',
      paid_at TEXT,
      transaction_id TEXT,
      UNIQUE(installment_id, period_no)
    );

CREATE TABLE installments (
      id TEXT PRIMARY KEY,
      title TEXT NOT NULL,
      merchant TEXT NOT NULL DEFAULT '',
      category_id TEXT REFERENCES categories(id) ON DELETE SET NULL,
      account_id TEXT REFERENCES accounts(id) ON DELETE SET NULL,
      principal_cents INTEGER NOT NULL,
      fee_total_cents INTEGER NOT NULL DEFAULT 0,
      total_cents INTEGER NOT NULL,
      total_periods INTEGER NOT NULL,
      start_month TEXT NOT NULL,
      due_day INTEGER NOT NULL DEFAULT 10,
      status TEXT NOT NULL DEFAULT 'active',
      note TEXT NOT NULL DEFAULT '',
      created_at TEXT NOT NULL,
      updated_at TEXT NOT NULL
    );

CREATE TABLE media (
  md5 TEXT PRIMARY KEY,
  r2_key TEXT NOT NULL UNIQUE,
  ext TEXT NOT NULL,
  mime_type TEXT NOT NULL,
  size INTEGER NOT NULL,
  width INTEGER,
  height INTEGER,
  original_name TEXT,
  created_at TEXT NOT NULL
, public_url TEXT);

CREATE TABLE members (
  id            TEXT PRIMARY KEY,
  name          TEXT NOT NULL UNIQUE,
  platform      TEXT NOT NULL DEFAULT '',
  category      TEXT NOT NULL DEFAULT '',
  owner         TEXT NOT NULL DEFAULT '',
  auto_renew    INTEGER NOT NULL DEFAULT 0,     -- 0/1 是否自动续费
  note          TEXT NOT NULL DEFAULT '',
  created_at    TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now')),
  updated_at    TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now'))
);

CREATE VIRTUAL TABLE notepad_fts USING fts5(note_id UNINDEXED,title_tokens,body_tokens,tokenize='unicode61');

CREATE TABLE notepad_images (
  id TEXT PRIMARY KEY,
  note_id TEXT NOT NULL REFERENCES notepad_notes(id) ON DELETE CASCADE,
  image_md5 TEXT NOT NULL REFERENCES images(md5) ON DELETE CASCADE,
  orig_filename TEXT NOT NULL,
  sha256 TEXT NOT NULL CHECK(length(sha256)=64),
  created_at INTEGER NOT NULL,
  UNIQUE(note_id,image_md5)
);

CREATE TABLE notepad_notes (
  id TEXT PRIMARY KEY,
  title TEXT NOT NULL DEFAULT '',
  content TEXT NOT NULL DEFAULT '',
  tags TEXT NOT NULL DEFAULT '[]',
  is_pinned INTEGER NOT NULL DEFAULT 0 CHECK(is_pinned IN (0,1)),
  version INTEGER NOT NULL DEFAULT 1,
  last_mutation TEXT NOT NULL,
  deleted_at INTEGER,
  created_at INTEGER NOT NULL,
  updated_at INTEGER NOT NULL
);

CREATE TABLE notepad_revisions (
  id TEXT PRIMARY KEY,
  note_id TEXT NOT NULL REFERENCES notepad_notes(id) ON DELETE CASCADE,
  title TEXT NOT NULL,
  content TEXT NOT NULL,
  tags TEXT NOT NULL DEFAULT '[]',
  version INTEGER NOT NULL,
  created_at INTEGER NOT NULL,
  UNIQUE(note_id,version)
);

CREATE TABLE pomodoro_session_images (
  id TEXT PRIMARY KEY,
  session_id TEXT NOT NULL REFERENCES pomodoro_sessions(id) ON DELETE CASCADE,
  image_md5 TEXT NOT NULL REFERENCES images(md5) ON DELETE CASCADE,
  orig_filename TEXT NOT NULL,
  sha256 TEXT NOT NULL CHECK(length(sha256)=64),
  sort_order INTEGER NOT NULL DEFAULT 0,
  created_at INTEGER NOT NULL,
  UNIQUE(session_id,image_md5)
);

CREATE TABLE pomodoro_sessions (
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

CREATE TABLE pomodoro_settings (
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

CREATE TABLE prepaid_cards (
      id TEXT PRIMARY KEY,
      name TEXT NOT NULL,
      merchant TEXT NOT NULL DEFAULT '',
      opening_balance_cents INTEGER NOT NULL DEFAULT 0,
      balance_cents INTEGER NOT NULL DEFAULT 0,
      total_paid_cents INTEGER NOT NULL DEFAULT 0,
      total_bonus_cents INTEGER NOT NULL DEFAULT 0,
      total_spent_cents INTEGER NOT NULL DEFAULT 0,
      card_number TEXT NOT NULL DEFAULT '',
      note TEXT NOT NULL DEFAULT '',
      color TEXT NOT NULL DEFAULT '#0f766e',
      archived INTEGER NOT NULL DEFAULT 0,
      created_at TEXT NOT NULL,
      updated_at TEXT NOT NULL
    );

CREATE TABLE records (
  id            TEXT PRIMARY KEY,
  member_id     TEXT NOT NULL REFERENCES members (id) ON DELETE CASCADE,
  price         REAL NOT NULL DEFAULT 0,        -- 本期总价
  currency      TEXT NOT NULL DEFAULT 'CNY',
  period        TEXT NOT NULL DEFAULT 'month',  -- day / week / month / quarter / half_year / year / custom
  period_value  INTEGER NOT NULL DEFAULT 1,     -- custom 时的自定义时长（配合 period_unit）
  period_unit   TEXT NOT NULL DEFAULT 'day',    -- custom 时长单位：day / week / month / year
  start_date    TEXT NOT NULL,                  -- YYYY-MM-DD
  expiry_date   TEXT NOT NULL,                  -- YYYY-MM-DD
  auto_renew    INTEGER NOT NULL DEFAULT 0,
  note          TEXT NOT NULL DEFAULT '',
  created_at    TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now')),
  updated_at    TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now'))
);

CREATE TABLE settings (
  key        TEXT PRIMARY KEY,
  value      TEXT NOT NULL,
  updated_at TEXT NOT NULL
);

CREATE TABLE tags (
      id INTEGER PRIMARY KEY AUTOINCREMENT,
      name TEXT NOT NULL UNIQUE COLLATE NOCASE,
      created_at INTEGER NOT NULL
    );

CREATE TABLE transactions (
      id TEXT PRIMARY KEY,
      tx_type TEXT NOT NULL,
      amount_cents INTEGER NOT NULL DEFAULT 0,
      prepaid_deduct_cents INTEGER NOT NULL DEFAULT 0,
      bonus_cents INTEGER NOT NULL DEFAULT 0,
      occurred_at TEXT NOT NULL,
      occurred_time TEXT NOT NULL DEFAULT '',
      occurred_month TEXT NOT NULL,
      account_id TEXT REFERENCES accounts(id) ON DELETE SET NULL,
      to_account_id TEXT REFERENCES accounts(id) ON DELETE SET NULL,
      prepaid_card_id TEXT REFERENCES prepaid_cards(id) ON DELETE SET NULL,
      category_id TEXT REFERENCES categories(id) ON DELETE SET NULL,
      installment_id TEXT REFERENCES installments(id) ON DELETE SET NULL,
      schedule_id TEXT REFERENCES installment_schedules(id) ON DELETE SET NULL,
      title TEXT NOT NULL DEFAULT '',
      note TEXT NOT NULL DEFAULT '',
      ai_raw TEXT,
      deleted_at TEXT,
      created_at TEXT NOT NULL,
      updated_at TEXT NOT NULL
    );

CREATE INDEX drive_deleted ON drive_nodes(deleted_at);

CREATE INDEX drive_object_ref ON drive_nodes(object_id);

CREATE INDEX drive_parent ON drive_nodes(parent_id,deleted_at,kind,name);

CREATE INDEX drive_sessions_expiry ON drive_share_sessions(expires_at);

CREATE INDEX drive_shares_target ON drive_shares(target_id,created_at);

CREATE UNIQUE INDEX drive_sibling_name ON drive_nodes(COALESCE(parent_id,''),name COLLATE NOCASE) WHERE deleted_at IS NULL;

CREATE INDEX drive_tickets_expiry ON drive_download_tickets(expires_at);

CREATE INDEX drive_uploads_status ON drive_uploads(status,updated_at);

CREATE INDEX drive_visits_share ON drive_share_visits(share_id,created_at DESC);

CREATE INDEX idx_ai_summaries_created ON ai_summaries (created_at DESC);

CREATE INDEX idx_attachments_entity ON attachments(entity_type, entity_id, sort_order);

CREATE INDEX idx_backup_logs_created ON backup_logs(created_at DESC);

CREATE INDEX idx_entries_active_date ON entries (deleted_at, pinned DESC, entry_date DESC, created_at DESC);

CREATE INDEX idx_entries_embedding_status ON entries (embedding_status) WHERE deleted_at IS NULL;

CREATE INDEX idx_entries_entry_date ON entries (entry_date);

CREATE INDEX idx_entries_location ON entries (location) WHERE deleted_at IS NULL AND location IS NOT NULL;

CREATE INDEX idx_entry_media_md5 ON entry_media (media_md5);

CREATE INDEX idx_entry_tags_tag ON entry_tags (tag_name);

CREATE INDEX idx_image_tags_tag_id ON image_tags(tag_id);

CREATE INDEX idx_images_created_at ON images(created_at DESC);

CREATE INDEX idx_images_ext ON images(ext);

CREATE INDEX idx_members_name ON members (name);

CREATE INDEX idx_notepad_deleted ON notepad_notes(deleted_at);

CREATE INDEX idx_notepad_images_md5 ON notepad_images(image_md5);

CREATE INDEX idx_notepad_images_note ON notepad_images(note_id,created_at);

CREATE INDEX idx_notepad_list ON notepad_notes(deleted_at,is_pinned DESC,updated_at DESC,id DESC);

CREATE INDEX idx_notepad_revisions ON notepad_revisions(note_id,version DESC);

CREATE INDEX idx_pomodoro_images_md5 ON pomodoro_session_images(image_md5);

CREATE INDEX idx_pomodoro_images_session ON pomodoro_session_images(session_id,sort_order);

CREATE INDEX idx_pomodoro_sessions_date ON pomodoro_sessions(local_date,type,status);

CREATE INDEX idx_pomodoro_sessions_started ON pomodoro_sessions(started_at DESC,id DESC);

CREATE INDEX idx_pomodoro_sessions_tag ON pomodoro_sessions(tag,local_date);

CREATE INDEX idx_records_expiry    ON records (expiry_date);

CREATE INDEX idx_records_member    ON records (member_id);

CREATE INDEX idx_records_start     ON records (start_date);

CREATE INDEX idx_schedules_due_month ON installment_schedules(due_month, status);

CREATE INDEX idx_schedules_installment ON installment_schedules(installment_id, period_no);

CREATE INDEX idx_tx_account ON transactions(account_id, deleted_at);

CREATE INDEX idx_tx_category ON transactions(category_id, occurred_month);

CREATE INDEX idx_tx_date ON transactions(occurred_at DESC, created_at DESC);

CREATE INDEX idx_tx_month ON transactions(occurred_month, deleted_at, occurred_at DESC);

CREATE INDEX idx_tx_prepaid ON transactions(prepaid_card_id, deleted_at);

CREATE TRIGGER drive_object_ready_insert BEFORE INSERT ON drive_nodes WHEN NEW.object_id IS NOT NULL AND NOT EXISTS(SELECT 1 FROM drive_objects WHERE id=NEW.object_id AND state='ready') BEGIN SELECT RAISE(ABORT,'drive object unavailable'); END;

-- Default singleton settings; not copied from the original account.
INSERT OR IGNORE INTO pomodoro_settings (id,updated_at) VALUES (1,unixepoch()*1000);
INSERT OR IGNORE INTO drive_settings (id,quota_bytes,updated_at) VALUES (1,21474836480,unixepoch()*1000);

-- Countdown events
CREATE TABLE IF NOT EXISTS countdown_events (
  id TEXT PRIMARY KEY,
  title TEXT NOT NULL CHECK(length(title) BETWEEN 1 AND 100),
  target_date TEXT NOT NULL,
  note TEXT NOT NULL DEFAULT '' CHECK(length(note)<=1000),
  repeat TEXT NOT NULL DEFAULT 'none' CHECK(repeat IN ('none','yearly')),
  pinned INTEGER NOT NULL DEFAULT 0 CHECK(pinned IN (0,1)),
  created_at INTEGER NOT NULL,
  updated_at INTEGER NOT NULL
);

-- Countdown comments and photo references
CREATE TABLE IF NOT EXISTS countdown_comments (
  id TEXT PRIMARY KEY,
  event_id TEXT NOT NULL REFERENCES countdown_events(id) ON DELETE CASCADE,
  content TEXT NOT NULL DEFAULT '' CHECK(length(content)<=2000),
  created_at INTEGER NOT NULL,
  updated_at INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS countdown_comments_event ON countdown_comments(event_id,created_at DESC,id DESC);
CREATE TABLE IF NOT EXISTS countdown_comment_images (
  comment_id TEXT NOT NULL REFERENCES countdown_comments(id) ON DELETE CASCADE,
  image_md5 TEXT NOT NULL REFERENCES images(md5) ON DELETE CASCADE,
  position INTEGER NOT NULL CHECK(position BETWEEN 0 AND 8),
  PRIMARY KEY(comment_id,image_md5)
);
CREATE INDEX IF NOT EXISTS countdown_comment_images_md5 ON countdown_comment_images(image_md5);
