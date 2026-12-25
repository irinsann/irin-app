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
