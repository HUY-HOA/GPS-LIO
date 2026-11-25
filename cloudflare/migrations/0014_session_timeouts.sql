-- Keep existing active users signed in during rollout, then enforce bounded sessions in Worker code.
-- New sessions expire after 90 days; requests also enforce 30 days without activity.
UPDATE sessions
SET expires_at = CAST(strftime('%s', 'now') AS INTEGER) + 90 * 24 * 60 * 60,
    last_seen_at = CAST(strftime('%s', 'now') AS INTEGER)
WHERE revoked_at IS NULL;
