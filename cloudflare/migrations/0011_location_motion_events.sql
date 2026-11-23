-- Enrich new history points with motion classification without altering existing rows.
ALTER TABLE locations ADD COLUMN acceleration_meters_per_second_squared REAL;
ALTER TABLE locations ADD COLUMN motion_state TEXT NOT NULL DEFAULT 'UNKNOWN';

CREATE INDEX IF NOT EXISTS idx_locations_device_motion_time
ON locations(device_id, motion_state, captured_at DESC);
