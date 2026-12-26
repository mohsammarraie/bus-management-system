-- Synthetic timetables and bookings. Run explicitly after Flyway V3.
BEGIN;

-- Serialize this seed with itself, then follow the booking service's bus lock protocol.
SELECT pg_advisory_xact_lock(604489703192);

DO $seed$
DECLARE
    example RECORD;
    route_row bus_management.routes%ROWTYPE;
    stop_count INTEGER;
    minutes INTEGER[];
    timetable_id BIGINT;
    target_bus_id BIGINT;
    service_day DATE;
    from_time TIMESTAMPTZ;
    to_time TIMESTAMPTZ;
    inserted_schedules INTEGER := 0;
    inserted_bookings INTEGER := 0;
    skipped_bookings INTEGER := 0;
BEGIN
    IF to_regclass('bus_management.schedule_assignments') IS NULL THEN
        RAISE EXCEPTION 'Start the scheduling backend to apply Flyway V3 before running this seed.';
    END IF;

    PERFORM id FROM bus_management.routes
    WHERE code IN ('DEMO-R1', 'DEMO-R2') ORDER BY id FOR SHARE;

    PERFORM id FROM bus_management.buses
    WHERE registration_number IN ('DEMO-BUS-001', 'DEMO-BUS-002') ORDER BY id FOR UPDATE;

    FOR example IN
        SELECT * FROM (VALUES
            ('DEMO-R1', 450, 12, 'DEMO-BUS-001'),  -- 07:30 campus service
            ('DEMO-R2', 1020, 12, 'DEMO-BUS-001'), -- 17:00 return service
            ('DEMO-R2', 1420, 15, 'DEMO-BUS-002')  -- 23:40 late service
        ) AS fixtures(route_code, first_minute, interval_minutes, registration)
    LOOP
        SELECT * INTO route_row FROM bus_management.routes
        WHERE code = example.route_code AND active;
        IF NOT FOUND THEN
            RAISE EXCEPTION 'Active route % is required. Load the routing examples first.', example.route_code;
        END IF;

        SELECT id INTO target_bus_id FROM bus_management.buses
        WHERE registration_number = example.registration AND active;
        IF NOT FOUND THEN
            RAISE EXCEPTION 'Active bus % is required. Load the bus examples first.', example.registration;
        END IF;

        SELECT count(*) INTO stop_count FROM bus_management.route_stops WHERE route_id = route_row.id;
        IF stop_count < 2 OR (stop_count - 1) * example.interval_minutes >= 1440 THEN
            RAISE EXCEPTION 'Route % needs a valid stop sequence for its sample timetable.', example.route_code;
        END IF;

        minutes := ARRAY(SELECT example.first_minute + step * example.interval_minutes
                         FROM generate_series(0, stop_count - 1) AS steps(step));

        -- Match the complete time sequence. Existing timetables and their bookings are left alone.
        IF EXISTS (
            SELECT 1 FROM bus_management.schedules s
            JOIN bus_management.schedule_stops p ON p.schedule_id = s.id
            WHERE s.route_id = route_row.id GROUP BY s.id
            HAVING array_agg(p.service_minute ORDER BY p.position) = minutes
        ) THEN
            CONTINUE;
        END IF;

        INSERT INTO bus_management.schedules (route_id, route_code, active)
        VALUES (route_row.id, route_row.code, true) RETURNING id INTO timetable_id;

        INSERT INTO bus_management.schedule_stops
            (schedule_id, position, stop_id, name_en, name_de, name_ar, service_minute)
        SELECT timetable_id, rs.position, stop.id, stop.name_en, stop.name_de, stop.name_ar,
               minutes[row_number() OVER (ORDER BY rs.position)]
        FROM bus_management.route_stops rs JOIN bus_management.stops stop ON stop.id = rs.stop_id
        WHERE rs.route_id = route_row.id;

        inserted_schedules := inserted_schedules + 1;
        FOREACH service_day IN ARRAY ARRAY[DATE '2027-01-15', DATE '2027-01-16']
        LOOP
            from_time := (service_day + make_interval(mins => minutes[1])) AT TIME ZONE 'Europe/Berlin';
            to_time := (service_day + make_interval(mins => minutes[stop_count])) AT TIME ZONE 'Europe/Berlin';

            IF EXISTS (
                SELECT 1 FROM bus_management.schedule_assignments booking
                WHERE booking.bus_id = target_bus_id
                  AND booking.starts_at <= to_time AND booking.ends_at >= from_time
            ) THEN
                skipped_bookings := skipped_bookings + 1;
                CONTINUE;
            END IF;

            INSERT INTO bus_management.schedule_assignments
                (schedule_id, bus_id, service_date, starts_at, ends_at)
            VALUES (timetable_id, target_bus_id, service_day, from_time, to_time);
            inserted_bookings := inserted_bookings + 1;
        END LOOP;
    END LOOP;

    RAISE NOTICE 'Added % timetables and % bookings. Skipped % conflicting bookings.',
        inserted_schedules, inserted_bookings, skipped_bookings;
END
$seed$;

COMMIT;
