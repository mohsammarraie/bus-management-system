CREATE TABLE drivers (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    subject varchar(255) NOT NULL UNIQUE,
    username varchar(255) NOT NULL
);

ALTER TABLE schedule_assignments
    ADD COLUMN driver_id bigint REFERENCES drivers (id),
    ADD CONSTRAINT schedule_assignments_trip_identity UNIQUE (id, bus_id, driver_id);

CREATE INDEX schedule_assignments_driver_date_idx
    ON schedule_assignments (driver_id, service_date, starts_at, id)
    WHERE driver_id IS NOT NULL;

CREATE TABLE trips (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    assignment_id bigint NOT NULL UNIQUE,
    driver_id bigint NOT NULL,
    bus_id bigint NOT NULL,
    registration_number varchar(32) NOT NULL,
    status varchar(12) NOT NULL,
    started_at timestamptz NOT NULL,
    ended_at timestamptz,
    CONSTRAINT trips_assignment_fk FOREIGN KEY (assignment_id, bus_id, driver_id)
        REFERENCES schedule_assignments (id, bus_id, driver_id),
    CONSTRAINT trips_lifecycle_check CHECK (
        (status = 'IN_PROGRESS' AND ended_at IS NULL)
        OR (status IN ('COMPLETED', 'CANCELLED') AND ended_at IS NOT NULL AND ended_at >= started_at)
    )
);

CREATE UNIQUE INDEX trips_active_driver_idx ON trips (driver_id) WHERE status = 'IN_PROGRESS';
CREATE UNIQUE INDEX trips_active_bus_idx ON trips (bus_id) WHERE status = 'IN_PROGRESS';
CREATE INDEX trips_driver_history_idx ON trips (driver_id, started_at DESC, id DESC);
