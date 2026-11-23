CREATE TABLE IF NOT EXISTS auth_challenges (
    id TEXT PRIMARY KEY NOT NULL,
    nonce_hash TEXT NOT NULL,
    expires_at INTEGER NOT NULL,
    consumed_at INTEGER,
    created_at INTEGER NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_auth_challenges_expiry
ON auth_challenges(expires_at);
