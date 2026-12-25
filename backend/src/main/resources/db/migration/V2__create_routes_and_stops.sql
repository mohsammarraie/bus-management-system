CREATE TABLE stops (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name_en VARCHAR(512) NOT NULL,
    name_de VARCHAR(512),
    name_ar VARCHAR(512),
    active BOOLEAN NOT NULL DEFAULT TRUE,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT ck_stops_name_en CHECK (name_en <> '' AND name_en !~ '(^[[:space:]]|[[:space:]]$|[[:cntrl:]])'),
    CONSTRAINT ck_stops_name_de CHECK (name_de IS NULL OR (name_de <> '' AND name_de !~ '(^[[:space:]]|[[:space:]]$|[[:cntrl:]])')),
    CONSTRAINT ck_stops_name_ar CHECK (name_ar IS NULL OR (name_ar <> '' AND name_ar !~ '(^[[:space:]]|[[:space:]]$|[[:cntrl:]])')),
    CONSTRAINT ck_stops_version CHECK (version >= 0)
);

CREATE TABLE routes (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    code VARCHAR(32) NOT NULL,
    source_en VARCHAR(512) NOT NULL,
    source_de VARCHAR(512),
    source_ar VARCHAR(512),
    destination_en VARCHAR(512) NOT NULL,
    destination_de VARCHAR(512),
    destination_ar VARCHAR(512),
    active BOOLEAN NOT NULL DEFAULT TRUE,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_routes_code UNIQUE (code),
    CONSTRAINT ck_routes_code CHECK (code ~ '^[A-Z0-9][A-Z0-9-]{0,31}$'),
    CONSTRAINT ck_routes_source_en CHECK (source_en <> '' AND source_en !~ '(^[[:space:]]|[[:space:]]$|[[:cntrl:]])'),
    CONSTRAINT ck_routes_source_de CHECK (source_de IS NULL OR (source_de <> '' AND source_de !~ '(^[[:space:]]|[[:space:]]$|[[:cntrl:]])')),
    CONSTRAINT ck_routes_source_ar CHECK (source_ar IS NULL OR (source_ar <> '' AND source_ar !~ '(^[[:space:]]|[[:space:]]$|[[:cntrl:]])')),
    CONSTRAINT ck_routes_destination_en CHECK (destination_en <> '' AND destination_en !~ '(^[[:space:]]|[[:space:]]$|[[:cntrl:]])'),
    CONSTRAINT ck_routes_destination_de CHECK (destination_de IS NULL OR (destination_de <> '' AND destination_de !~ '(^[[:space:]]|[[:space:]]$|[[:cntrl:]])')),
    CONSTRAINT ck_routes_destination_ar CHECK (destination_ar IS NULL OR (destination_ar <> '' AND destination_ar !~ '(^[[:space:]]|[[:space:]]$|[[:cntrl:]])')),
    CONSTRAINT ck_routes_version CHECK (version >= 0)
);

CREATE TABLE route_stops (
    route_id BIGINT NOT NULL,
    position INTEGER NOT NULL,
    stop_id BIGINT NOT NULL,
    PRIMARY KEY (route_id, position),
    CONSTRAINT fk_route_stops_route FOREIGN KEY (route_id) REFERENCES routes (id),
    CONSTRAINT fk_route_stops_stop FOREIGN KEY (stop_id) REFERENCES stops (id),
    CONSTRAINT ck_route_stops_position CHECK (position BETWEEN 0 AND 99),
    -- Check the final ordering at commit, allowing two existing stops to swap positions.
    CONSTRAINT uq_route_stops_stop UNIQUE (route_id, stop_id) DEFERRABLE INITIALLY DEFERRED
);

CREATE INDEX ix_route_stops_stop ON route_stops (stop_id);
