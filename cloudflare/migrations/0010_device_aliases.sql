-- Preserve old installation IDs after a duplicate device record is merged.
-- The legacy ID intentionally has no FK: the former devices row has been removed.
CREATE TABLE IF NOT EXISTS device_aliases (
    legacy_device_id TEXT PRIMARY KEY,
    canonical_device_id TEXT NOT NULL REFERENCES devices(id) ON DELETE CASCADE,
    owner_user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    created_at INTEGER NOT NULL,
    CHECK (legacy_device_id <> canonical_device_id)
);

CREATE INDEX IF NOT EXISTS idx_device_aliases_canonical
ON device_aliases(canonical_device_id);
