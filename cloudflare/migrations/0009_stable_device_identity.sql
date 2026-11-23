-- Stable per-app, per-account device identity to avoid duplicate rows after reinstall.
ALTER TABLE devices ADD COLUMN device_key TEXT;

CREATE UNIQUE INDEX IF NOT EXISTS idx_devices_owner_device_key
ON devices(owner_user_id, device_key)
WHERE device_key IS NOT NULL AND device_key <> '';
