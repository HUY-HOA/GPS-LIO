-- Existing active sessions remain valid until explicitly revoked or logged out.
-- expires_at is retained for schema compatibility and is no longer an authorization condition.
UPDATE sessions
SET expires_at = 253402300799
WHERE revoked_at IS NULL;
