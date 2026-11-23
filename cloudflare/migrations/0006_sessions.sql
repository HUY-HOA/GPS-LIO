-- Store opaque bearer-session hashes in D1; raw session tokens are returned once to the client.
-- No signing secret is required by the Worker.
CREATE TABLE IF NOT EXISTS sessions (
    id TEXT PRIMARY KEY,
    user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    token_hash TEXT NOT NULL UNIQUE,
    created_at INTEGER NOT NULL,
    expires_at INTEGER NOT NULL,
    last_seen_at INTEGER NOT NULL,
    revoked_at INTEGER
);

CREATE INDEX IF NOT EXISTS idx_sessions_user_expiry
ON sessions(user_id, expires_at DESC);

CREATE INDEX IF NOT EXISTS idx_sessions_expiry
ON sessions(expires_at);
