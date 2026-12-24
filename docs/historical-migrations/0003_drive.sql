CREATE TABLE IF NOT EXISTS drive_settings (
 id INTEGER PRIMARY KEY CHECK(id=1), quota_bytes INTEGER NOT NULL DEFAULT 21474836480 CHECK(quota_bytes>=1073741824),
 updated_at INTEGER NOT NULL
);
INSERT OR IGNORE INTO drive_settings(id,quota_bytes,updated_at) VALUES(1,21474836480,unixepoch()*1000);
CREATE TABLE IF NOT EXISTS drive_objects (
 id TEXT PRIMARY KEY, r2_key TEXT NOT NULL UNIQUE, size INTEGER NOT NULL CHECK(size>=0), mime TEXT NOT NULL DEFAULT 'application/octet-stream',
 etag TEXT NOT NULL DEFAULT '', state TEXT NOT NULL DEFAULT 'ready' CHECK(state IN ('ready','deleting')),created_at INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS drive_nodes (
 id TEXT PRIMARY KEY, parent_id TEXT REFERENCES drive_nodes(id) ON DELETE CASCADE,
 kind TEXT NOT NULL CHECK(kind IN ('folder','file')), name TEXT NOT NULL, object_id TEXT REFERENCES drive_objects(id),
 note TEXT NOT NULL DEFAULT '', tags TEXT NOT NULL DEFAULT '[]', starred INTEGER NOT NULL DEFAULT 0 CHECK(starred IN (0,1)),
 created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL, deleted_at INTEGER,
 CHECK((kind='folder' AND object_id IS NULL) OR (kind='file' AND object_id IS NOT NULL))
);
CREATE UNIQUE INDEX IF NOT EXISTS drive_sibling_name ON drive_nodes(COALESCE(parent_id,''),name COLLATE NOCASE) WHERE deleted_at IS NULL;
CREATE INDEX IF NOT EXISTS drive_parent ON drive_nodes(parent_id,deleted_at,kind,name);
CREATE INDEX IF NOT EXISTS drive_object_ref ON drive_nodes(object_id);
CREATE INDEX IF NOT EXISTS drive_deleted ON drive_nodes(deleted_at);
CREATE TABLE IF NOT EXISTS drive_uploads (
 id TEXT PRIMARY KEY, parent_id TEXT, name TEXT NOT NULL, mime TEXT NOT NULL, size INTEGER NOT NULL,
 fingerprint TEXT NOT NULL, upload_id TEXT, part_size INTEGER NOT NULL, mode TEXT NOT NULL CHECK(mode IN ('single','multipart')),
 status TEXT NOT NULL DEFAULT 'initializing' CHECK(status IN ('initializing','open','finalizing','done','cancelled')),
 created_at INTEGER NOT NULL,updated_at INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS drive_uploads_status ON drive_uploads(status,updated_at);
CREATE TABLE IF NOT EXISTS drive_upload_parts (
 upload_id TEXT NOT NULL REFERENCES drive_uploads(id) ON DELETE CASCADE, part_number INTEGER NOT NULL, etag TEXT NOT NULL,size INTEGER NOT NULL,
 PRIMARY KEY(upload_id,part_number)
);
CREATE TABLE IF NOT EXISTS drive_shares (
 id TEXT PRIMARY KEY, target_id TEXT NOT NULL REFERENCES drive_nodes(id) ON DELETE CASCADE,
 token TEXT NOT NULL UNIQUE, token_hash TEXT NOT NULL UNIQUE, password_hash TEXT, salt TEXT,
 expires_at INTEGER, revoked_at INTEGER, allow_preview INTEGER NOT NULL DEFAULT 1 CHECK(allow_preview IN (0,1)),
 max_downloads INTEGER, download_count INTEGER NOT NULL DEFAULT 0, created_at INTEGER NOT NULL, last_access_at INTEGER,
 CHECK(max_downloads IS NULL OR max_downloads>0)
);
CREATE INDEX IF NOT EXISTS drive_shares_target ON drive_shares(target_id,created_at);
CREATE TABLE IF NOT EXISTS drive_share_sessions(
 id TEXT PRIMARY KEY, share_id TEXT NOT NULL REFERENCES drive_shares(id) ON DELETE CASCADE,expires_at INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS drive_sessions_expiry ON drive_share_sessions(expires_at);
CREATE TABLE IF NOT EXISTS drive_download_tickets(
 id TEXT PRIMARY KEY, share_id TEXT NOT NULL REFERENCES drive_shares(id) ON DELETE CASCADE,
 session_id TEXT NOT NULL REFERENCES drive_share_sessions(id) ON DELETE CASCADE, node_id TEXT NOT NULL REFERENCES drive_nodes(id) ON DELETE CASCADE,
 expires_at INTEGER NOT NULL, preview INTEGER NOT NULL CHECK(preview IN (0,1))
);
CREATE INDEX IF NOT EXISTS drive_tickets_expiry ON drive_download_tickets(expires_at);
CREATE TABLE IF NOT EXISTS drive_share_visits(
 id TEXT PRIMARY KEY, share_id TEXT NOT NULL REFERENCES drive_shares(id) ON DELETE CASCADE,
 action TEXT NOT NULL, node_name TEXT NOT NULL DEFAULT '', created_at INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS drive_visits_share ON drive_share_visits(share_id,created_at DESC);
CREATE TABLE IF NOT EXISTS drive_share_attempts(
 id TEXT PRIMARY KEY, window_start INTEGER NOT NULL, attempts INTEGER NOT NULL
);
CREATE TRIGGER IF NOT EXISTS drive_object_ready_insert BEFORE INSERT ON drive_nodes WHEN NEW.object_id IS NOT NULL AND NOT EXISTS(SELECT 1 FROM drive_objects WHERE id=NEW.object_id AND state='ready') BEGIN SELECT RAISE(ABORT,'drive object unavailable'); END;
