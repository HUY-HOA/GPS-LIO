CREATE TABLE IF NOT EXISTS geofence_states (
    geofence_id TEXT PRIMARY KEY NOT NULL REFERENCES geofences(id) ON DELETE CASCADE,
    is_inside INTEGER NOT NULL CHECK (is_inside IN (0, 1)),
    last_captured_at INTEGER NOT NULL,
    last_location_id TEXT NOT NULL,
    updated_at INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS geofence_events (
    id TEXT PRIMARY KEY NOT NULL,
    geofence_id TEXT NOT NULL REFERENCES geofences(id) ON DELETE CASCADE,
    device_id TEXT NOT NULL REFERENCES devices(id) ON DELETE CASCADE,
    location_id TEXT NOT NULL REFERENCES locations(id) ON DELETE CASCADE,
    event_type TEXT NOT NULL CHECK (event_type IN ('entered', 'exited')),
    distance_meters REAL NOT NULL,
    captured_at INTEGER NOT NULL,
    created_at INTEGER NOT NULL,
    UNIQUE(geofence_id, location_id)
);

CREATE INDEX IF NOT EXISTS idx_geofence_events_device_time
ON geofence_events(device_id, captured_at DESC);
