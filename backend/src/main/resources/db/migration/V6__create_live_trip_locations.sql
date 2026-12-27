CREATE TABLE trip_locations (
    trip_id bigint PRIMARY KEY REFERENCES trips (id) ON DELETE CASCADE,
    latitude double precision NOT NULL CHECK (latitude BETWEEN -90 AND 90),
    longitude double precision NOT NULL CHECK (longitude BETWEEN -180 AND 180),
    accuracy_meters double precision NOT NULL CHECK (accuracy_meters BETWEEN 0 AND 10000),
    captured_at timestamptz NOT NULL,
    received_at timestamptz NOT NULL
);

CREATE INDEX trips_active_listing_idx ON trips (started_at DESC, id DESC) WHERE status = 'IN_PROGRESS';
