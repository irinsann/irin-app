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
