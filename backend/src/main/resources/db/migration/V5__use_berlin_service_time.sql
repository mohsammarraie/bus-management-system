-- Rebuild planned instants from the timetable's saved wall-clock times.
-- Actual trip timestamps record events that already happened.
CREATE TEMP TABLE berlin_booking_windows ON COMMIT DROP AS
WITH local_stops AS (
    SELECT assignment.id, stop.position,
           assignment.service_date + make_interval(mins => stop.service_minute) AS local_time
    FROM schedule_assignments assignment
    JOIN schedule_stops stop ON stop.schedule_id = assignment.schedule_id
), berlin_stops AS (
    SELECT *, local_time AT TIME ZONE 'Europe/Berlin' AS instant
    FROM local_stops
)
SELECT id,
       (array_agg(instant ORDER BY position))[1] AS starts_at,
       (array_agg(instant ORDER BY position DESC))[1] AS ends_at,
       count(*) AS stop_count,
       bool_or((instant AT TIME ZONE 'Europe/Berlin') <> local_time
           OR ((instant - interval '1 hour') AT TIME ZONE 'Europe/Berlin') = local_time
           OR ((instant + interval '1 hour') AT TIME ZONE 'Europe/Berlin') = local_time) AS invalid_clock
FROM berlin_stops
GROUP BY id;

DO $migration$
DECLARE
    invalid_booking bigint;
    conflicting_booking bigint;
BEGIN
    SELECT assignment.id INTO invalid_booking
    FROM schedule_assignments assignment
    LEFT JOIN berlin_booking_windows candidate ON candidate.id = assignment.id
    WHERE candidate.id IS NULL OR candidate.stop_count < 2 OR candidate.invalid_clock
        OR candidate.starts_at >= candidate.ends_at
    ORDER BY assignment.id LIMIT 1;
    IF FOUND THEN
        RAISE EXCEPTION 'Cannot convert booking % to Europe/Berlin: missing stops or an ambiguous/nonexistent timetable time. Review it before upgrading.',
            invalid_booking;
    END IF;

    -- Include adjacent intervals because booking writes reject touching windows as well as overlaps.
    WITH ordered AS (
        SELECT candidate.id, candidate.starts_at,
               max(candidate.ends_at) OVER (
                   PARTITION BY assignment.bus_id ORDER BY candidate.starts_at, candidate.id
                   ROWS BETWEEN UNBOUNDED PRECEDING AND 1 PRECEDING
               ) AS previous_end
        FROM berlin_booking_windows candidate
        JOIN schedule_assignments assignment ON assignment.id = candidate.id
    )
    SELECT id INTO conflicting_booking FROM ordered WHERE starts_at <= previous_end ORDER BY id LIMIT 1;
    IF FOUND THEN
        RAISE EXCEPTION 'Cannot convert booking % to Europe/Berlin: its bus has conflicting reservations. Review the bookings before upgrading.',
            conflicting_booking;
    END IF;
END
$migration$;

UPDATE schedule_assignments assignment
SET starts_at = berlin.starts_at, ends_at = berlin.ends_at, version = assignment.version + 1
FROM berlin_booking_windows berlin
WHERE berlin.id = assignment.id
  AND (assignment.starts_at, assignment.ends_at) IS DISTINCT FROM (berlin.starts_at, berlin.ends_at);
