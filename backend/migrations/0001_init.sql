CREATE TABLE IF NOT EXISTS licenses (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  key_hash TEXT NOT NULL UNIQUE,
  duration_days INTEGER,
  created_at INTEGER NOT NULL,
  activated_at INTEGER,
  expires_at INTEGER,
  revoked_at INTEGER
);

CREATE TABLE IF NOT EXISTS apps (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  slug TEXT NOT NULL UNIQUE,
  name TEXT NOT NULL,
  description TEXT NOT NULL,
  category TEXT NOT NULL,
  version TEXT NOT NULL,
  size_bytes INTEGER NOT NULL DEFAULT 0,
  icon_url TEXT,
  r2_key TEXT NOT NULL,
  published INTEGER NOT NULL DEFAULT 0,
  updated_at INTEGER NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_apps_published_updated ON apps(published, updated_at);
CREATE INDEX IF NOT EXISTS idx_licenses_key_hash ON licenses(key_hash);
