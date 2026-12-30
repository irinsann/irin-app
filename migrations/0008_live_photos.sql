CREATE TABLE IF NOT EXISTS pic_live (
  photo TEXT PRIMARY KEY REFERENCES images(md5) ON DELETE CASCADE,
  movie TEXT REFERENCES images(md5) ON DELETE CASCADE,
  start_byte INTEGER,
  byte_count INTEGER,
  CHECK ((movie IS NOT NULL AND movie <> photo AND start_byte IS NULL AND byte_count IS NULL)
    OR (movie IS NULL AND start_byte IS NOT NULL AND start_byte > 0 AND byte_count IS NOT NULL AND byte_count > 0))
);
