CREATE TABLE schedules (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    route_id BIGINT NOT NULL REFERENCES routes(id),
    route_code VARCHAR(32) NOT NULL,
    active BOOLEAN NOT NULL,
    version BIGINT NOT NULL DEFAULT 0 CHECK (version >= 0)
);

CREATE INDEX ix_schedules_route_id ON schedules (route_id, id);

CREATE TABLE schedule_stops (
    schedule_id BIGINT NOT NULL REFERENCES schedules(id) ON DELETE CASCADE,
    position INTEGER NOT NULL CHECK (position BETWEEN 0 AND 99),
    stop_id BIGINT NOT NULL REFERENCES stops(id),
    name_en VARCHAR(512) NOT NULL,
    name_de VARCHAR(512),
    name_ar VARCHAR(512),
    service_minute INTEGER NOT NULL CHECK (service_minute BETWEEN 0 AND 2879),
    PRIMARY KEY (schedule_id, position),
    UNIQUE (schedule_id, stop_id),
    UNIQUE (schedule_id, service_minute)
);

CREATE INDEX ix_schedule_stops_stop_id ON schedule_stops (stop_id);

CREATE TABLE schedule_assignments (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    schedule_id BIGINT NOT NULL REFERENCES schedules(id),
    bus_id BIGINT NOT NULL REFERENCES buses(id),
    service_date DATE NOT NULL,
    starts_at TIMESTAMPTZ NOT NULL,
    ends_at TIMESTAMPTZ NOT NULL,
    version BIGINT NOT NULL DEFAULT 0 CHECK (version >= 0),
    CONSTRAINT uq_schedule_assignment_date UNIQUE (schedule_id, service_date),
    CONSTRAINT ck_schedule_assignment_window CHECK (ends_at > starts_at)
);

CREATE INDEX ix_schedule_assignments_bus_window ON schedule_assignments (bus_id, starts_at, ends_at);
CREATE INDEX ix_schedule_assignments_overview ON schedule_assignments (service_date, starts_at, id);
