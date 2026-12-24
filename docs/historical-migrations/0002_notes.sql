CREATE TABLE IF NOT EXISTS notepad_notes (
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
CREATE INDEX IF NOT EXISTS idx_notepad_list ON notepad_notes(deleted_at,is_pinned DESC,updated_at DESC,id DESC);
CREATE INDEX IF NOT EXISTS idx_notepad_deleted ON notepad_notes(deleted_at);
CREATE VIRTUAL TABLE IF NOT EXISTS notepad_fts USING fts5(note_id UNINDEXED,title_tokens,body_tokens,tokenize='unicode61');
CREATE TABLE IF NOT EXISTS notepad_revisions (
  id TEXT PRIMARY KEY,
  note_id TEXT NOT NULL REFERENCES notepad_notes(id) ON DELETE CASCADE,
  title TEXT NOT NULL,
  content TEXT NOT NULL,
  tags TEXT NOT NULL DEFAULT '[]',
  version INTEGER NOT NULL,
  created_at INTEGER NOT NULL,
  UNIQUE(note_id,version)
);
CREATE INDEX IF NOT EXISTS idx_notepad_revisions ON notepad_revisions(note_id,version DESC);
CREATE TABLE IF NOT EXISTS notepad_images (
  id TEXT PRIMARY KEY,
  note_id TEXT NOT NULL REFERENCES notepad_notes(id) ON DELETE CASCADE,
  image_md5 TEXT NOT NULL REFERENCES images(md5) ON DELETE CASCADE,
  orig_filename TEXT NOT NULL,
  sha256 TEXT NOT NULL CHECK(length(sha256)=64),
  created_at INTEGER NOT NULL,
  UNIQUE(note_id,image_md5)
);
CREATE INDEX IF NOT EXISTS idx_notepad_images_note ON notepad_images(note_id,created_at);
CREATE INDEX IF NOT EXISTS idx_notepad_images_md5 ON notepad_images(image_md5);
