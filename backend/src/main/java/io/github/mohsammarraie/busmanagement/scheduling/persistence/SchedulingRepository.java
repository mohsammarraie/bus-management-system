package io.github.mohsammarraie.busmanagement.scheduling.persistence;

import io.github.mohsammarraie.busmanagement.routing.domain.LocalizedText;
import io.github.mohsammarraie.busmanagement.scheduling.api.ScheduleModels.*;
import io.github.mohsammarraie.busmanagement.scheduling.domain.ServiceTimes;
import io.github.mohsammarraie.busmanagement.trips.api.TripModels.AssignmentStatus;
import io.github.mohsammarraie.busmanagement.trips.api.TripModels.DriverAssignmentRow;
import io.github.mohsammarraie.busmanagement.trips.api.TripModels.TripStatus;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class SchedulingRepository {
    public record RouteInfo(long id, String code, boolean active) {}
    public record StopSnapshot(long id, LocalizedText name) {}
    public record BusInfo(long id, boolean active) {}
    private record ScheduleRow(long id, long routeId, String routeCode, boolean active, long version) {}

    private static final String SCHEMA = "bus_management.";
    private static final String ASSIGNMENTS = """
            SELECT a.id, a.schedule_id, s.route_id, s.route_code, a.bus_id, b.registration_number,
                   a.service_date, a.starts_at, a.ends_at, a.version, a.driver_id, d.username AS driver_username,
                   t.id AS trip_id, t.status AS trip_status
            FROM bus_management.schedule_assignments a
            JOIN bus_management.schedules s ON s.id = a.schedule_id
            JOIN bus_management.buses b ON b.id = a.bus_id
            LEFT JOIN bus_management.drivers d ON d.id = a.driver_id
            LEFT JOIN bus_management.trips t ON t.assignment_id = a.id
            """;
    private final JdbcClient jdbc;

    public SchedulingRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<RouteInfo> lockRoute(long id) {
        return jdbc.sql("SELECT id, code, active FROM " + SCHEMA + "routes WHERE id = ? FOR SHARE")
                .param(id).query(RouteInfo.class).optional();
    }

    public List<StopSnapshot> routeStops(long id) {
        return jdbc.sql("""
                SELECT s.id, s.name_en, s.name_de, s.name_ar
                FROM bus_management.route_stops rs JOIN bus_management.stops s ON s.id = rs.stop_id
                WHERE rs.route_id = ? ORDER BY rs.position
                """).param(id).query((rs, row) -> new StopSnapshot(rs.getLong("id"), name(rs))).list();
    }

    public List<BusInfo> lockBuses(List<Long> ids) {
        return jdbc.sql("SELECT id, active FROM " + SCHEMA + "buses WHERE id IN (:ids) ORDER BY id FOR UPDATE")
                .param("ids", ids).query(BusInfo.class).list();
    }

    public Optional<Schedule> schedule(long id, boolean lock) {
        return jdbc.sql("SELECT * FROM " + SCHEMA + "schedules WHERE id = ?" + (lock ? " FOR UPDATE" : ""))
                .param(id).query(ScheduleRow.class).optional()
                .map(row -> toSchedule(row, jdbc.sql("""
                        SELECT stop_id, name_en, name_de, name_ar, service_minute FROM bus_management.schedule_stops
                        WHERE schedule_id = ? ORDER BY position
                        """).param(id).query((rs, index) -> scheduledStop(rs)).list()));
    }

    public Page<Schedule> schedules(Long routeId, int page, int size) {
        String filter = routeId == null ? "" : " WHERE route_id = :routeId";
        var list = jdbc.sql("SELECT * FROM " + SCHEMA + "schedules" + filter + " ORDER BY id LIMIT :size OFFSET :offset")
                .param("size", size).param("offset", page * size);
        var count = jdbc.sql("SELECT count(*) FROM " + SCHEMA + "schedules" + filter);
        if (routeId != null) {
            list.param("routeId", routeId);
            count.param("routeId", routeId);
        }
        List<ScheduleRow> rows = list.query(ScheduleRow.class).list();
        var times = new HashMap<Long, List<ScheduledStop>>();
        if (!rows.isEmpty()) {
            jdbc.sql("""
                    SELECT schedule_id, stop_id, name_en, name_de, name_ar, service_minute
                    FROM bus_management.schedule_stops WHERE schedule_id IN (:ids) ORDER BY schedule_id, position
                    """).param("ids", rows.stream().map(ScheduleRow::id).toList())
                    .query((rs, index) -> {
                        times.computeIfAbsent(rs.getLong("schedule_id"), ignored -> new ArrayList<>())
                                .add(scheduledStop(rs));
                        return rs.getLong("schedule_id");
                    }).list();
        }
        return Page.of(rows.stream().map(row -> toSchedule(row, times.getOrDefault(row.id(), List.of()))).toList(),
                page, size, count.query(Long.class).single());
    }

    public long insertSchedule(RouteInfo route, boolean active) {
        return jdbc.sql("INSERT INTO " + SCHEMA + "schedules (route_id, route_code, active) VALUES (?, ?, ?) RETURNING id")
                .params(route.id(), route.code(), active).query(Long.class).single();
    }

    public void updateSchedule(long id, String code, boolean active) {
        jdbc.sql("UPDATE " + SCHEMA + "schedules SET route_code = ?, active = ?, version = version + 1 WHERE id = ?")
                .params(code, active, id).update();
    }

    public void replaceStops(long scheduleId, List<StopSnapshot> stops, List<Integer> minutes) {
        jdbc.sql("DELETE FROM " + SCHEMA + "schedule_stops WHERE schedule_id = ?").param(scheduleId).update();
        for (int position = 0; position < stops.size(); position++) {
            StopSnapshot stop = stops.get(position);
            jdbc.sql("""
                    INSERT INTO bus_management.schedule_stops
                    (schedule_id, position, stop_id, name_en, name_de, name_ar, service_minute)
                    VALUES (?, ?, ?, ?, ?, ?, ?)
                    """).params(scheduleId, position, stop.id(), stop.name().en(), stop.name().de(), stop.name().ar(),
                    minutes.get(position)).update();
        }
    }

    public boolean hasAssignments(long scheduleId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM " + SCHEMA + "schedule_assignments WHERE schedule_id = ?)")
                .param(scheduleId).query(Boolean.class).single();
    }

    public void deleteSchedule(long id) {
        jdbc.sql("DELETE FROM " + SCHEMA + "schedules WHERE id = ?").param(id).update();
    }

    public Optional<Assignment> assignment(long id) {
        return jdbc.sql(ASSIGNMENTS + " WHERE a.id = ?").param(id).query(SchedulingRepository::toAssignment).optional();
    }

    public void assignDriver(long assignmentId, Long driverId) {
        jdbc.sql("UPDATE " + SCHEMA + "schedule_assignments SET driver_id = ?, version = version + 1 WHERE id = ?")
                .param(driverId).param(assignmentId).update();
    }

    public Page<DriverAssignmentRow> driverAssignments(LocalDate date, long driverId, Instant now,
                                                       Instant latestReadyDeparture, int page, int size) {
        String where = " WHERE a.driver_id = :driverId" + (date == null ? "" : " AND a.service_date = :date");
        var list = jdbc.sql("""
                WITH bookings AS (%s%s), classified AS (
                    SELECT bookings.*, CASE
                        WHEN trip_status IS NOT NULL THEN trip_status
                        WHEN ends_at <= :now THEN 'MISSED'
                        WHEN starts_at <= :latestReadyDeparture THEN 'READY_TO_START'
                        ELSE 'UPCOMING'
                    END AS assignment_status
                    FROM bookings
                )
                SELECT * FROM classified
                ORDER BY CASE assignment_status
                    WHEN 'IN_PROGRESS' THEN 0
                    WHEN 'READY_TO_START' THEN 1
                    WHEN 'UPCOMING' THEN 2
                    WHEN 'CANCELLED' THEN 4
                    ELSE 3
                END,
                CASE WHEN assignment_status IN ('READY_TO_START', 'UPCOMING') THEN starts_at END ASC,
                starts_at DESC, id DESC
                LIMIT :size OFFSET :offset
                """.formatted(ASSIGNMENTS, where))
                .param("driverId", driverId)
                .param("now", now.atOffset(ZoneOffset.UTC))
                .param("latestReadyDeparture", latestReadyDeparture.atOffset(ZoneOffset.UTC))
                .param("size", size).param("offset", page * size);
        var count = jdbc.sql("SELECT count(*) FROM " + SCHEMA + "schedule_assignments a" + where)
                .param("driverId", driverId);
        if (date != null) {
            list.param("date", date);
            count.param("date", date);
        }
        var rows = list.query((rs, index) -> new DriverAssignmentRow(toAssignment(rs, index),
                AssignmentStatus.valueOf(rs.getString("assignment_status")))).list();
        return Page.of(rows, page, size, count.query(Long.class).single());
    }

    public Page<Assignment> assignments(LocalDate date, Long busId, Long driverId, int page, int size) {
        var where = new StringBuilder(" WHERE TRUE");
        if (date != null) where.append(" AND a.service_date = :date");
        if (busId != null) where.append(" AND a.bus_id = :busId");
        if (driverId != null) where.append(" AND a.driver_id = :driverId");
        var list = jdbc.sql(ASSIGNMENTS + where + " ORDER BY a.service_date, a.starts_at, a.id LIMIT :size OFFSET :offset")
                .param("size", size).param("offset", page * size);
        var count = jdbc.sql("SELECT count(*) FROM " + SCHEMA + "schedule_assignments a" + where);
        if (date != null) {
            list.param("date", date);
            count.param("date", date);
        }
        if (busId != null) {
            list.param("busId", busId);
            count.param("busId", busId);
        }
        if (driverId != null) {
            list.param("driverId", driverId);
            count.param("driverId", driverId);
        }
        return Page.of(list.query(SchedulingRepository::toAssignment).list(), page, size, count.query(Long.class).single());
    }

    public boolean scheduleDateTaken(long scheduleId, LocalDate date, long except) {
        return jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM bus_management.schedule_assignments
                WHERE schedule_id = ? AND service_date = ? AND id <> ?)
                """).params(scheduleId, date, except).query(Boolean.class).single();
    }

    public boolean busWindowTaken(long busId, OffsetDateTime start, OffsetDateTime end, long except) {
        return jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM bus_management.schedule_assignments
                WHERE bus_id = ? AND starts_at <= ? AND ends_at >= ? AND id <> ?)
                """).params(busId, end, start, except).query(Boolean.class).single();
    }

    public long insertAssignment(long scheduleId, long busId, LocalDate date, OffsetDateTime start, OffsetDateTime end) {
        return jdbc.sql("""
                INSERT INTO bus_management.schedule_assignments (schedule_id, bus_id, service_date, starts_at, ends_at)
                VALUES (?, ?, ?, ?, ?) RETURNING id
                """).params(scheduleId, busId, date, start, end).query(Long.class).single();
    }

    public void updateAssignment(long id, long busId, LocalDate date, OffsetDateTime start, OffsetDateTime end) {
        jdbc.sql("""
                UPDATE bus_management.schedule_assignments
                SET bus_id = ?, service_date = ?, starts_at = ?, ends_at = ?, version = version + 1 WHERE id = ?
                """).params(busId, date, start, end, id).update();
    }

    public void deleteAssignment(long id) {
        jdbc.sql("DELETE FROM " + SCHEMA + "schedule_assignments WHERE id = ?").param(id).update();
    }

    private static Schedule toSchedule(ScheduleRow row, List<ScheduledStop> stops) {
        return new Schedule(row.id(), row.routeId(), row.routeCode(), row.active(), row.version(),
                ServiceTimes.ZONE.getId(), List.copyOf(stops));
    }

    private static ScheduledStop scheduledStop(ResultSet rs) throws SQLException {
        int minute = rs.getInt("service_minute");
        return new ScheduledStop(rs.getLong("stop_id"), name(rs), ServiceTimes.clock(minute),
                ServiceTimes.dayOffset(minute));
    }

    private static LocalizedText name(ResultSet rs) throws SQLException {
        return new LocalizedText(rs.getString("name_en"), rs.getString("name_de"), rs.getString("name_ar"));
    }

    private static Assignment toAssignment(ResultSet rs, int index) throws SQLException {
        String status = rs.getString("trip_status");
        return new Assignment(rs.getLong("id"), rs.getLong("schedule_id"), rs.getLong("route_id"),
                rs.getString("route_code"), rs.getLong("bus_id"), rs.getString("registration_number"),
                rs.getObject("service_date", LocalDate.class),
                rs.getObject("starts_at", OffsetDateTime.class).toInstant(),
                rs.getObject("ends_at", OffsetDateTime.class).toInstant(),
                ServiceTimes.ZONE.getId(), rs.getLong("version"), rs.getObject("driver_id", Long.class),
                rs.getString("driver_username"), rs.getObject("trip_id", Long.class),
                status == null ? null : TripStatus.valueOf(status));
    }
}
