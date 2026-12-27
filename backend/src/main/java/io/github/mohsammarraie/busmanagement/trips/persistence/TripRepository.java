package io.github.mohsammarraie.busmanagement.trips.persistence;

import io.github.mohsammarraie.busmanagement.scheduling.api.ScheduleModels.Page;
import io.github.mohsammarraie.busmanagement.trips.api.TripModels.*;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class TripRepository {
    private static final String TRIPS = """
            SELECT t.*, a.schedule_id, a.service_date, a.starts_at, a.ends_at, s.route_id, s.route_code
            FROM bus_management.trips t
            JOIN bus_management.schedule_assignments a ON a.id = t.assignment_id
            JOIN bus_management.schedules s ON s.id = a.schedule_id
            """;

    private final JdbcClient jdbc;

    public TripRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Driver registerDriver(String subject, String username) {
        return jdbc.sql("""
                INSERT INTO bus_management.drivers (subject, username) VALUES (?, ?)
                ON CONFLICT (subject) DO UPDATE SET username = EXCLUDED.username
                RETURNING id, username
                """).params(subject, username).query(Driver.class).single();
    }

    public Optional<Driver> driverBySubject(String subject) {
        return jdbc.sql("SELECT id, username FROM bus_management.drivers WHERE subject = ?")
                .param(subject).query(Driver.class).optional();
    }

    public boolean driverExists(long id) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM bus_management.drivers WHERE id = ?)")
                .param(id).query(Boolean.class).single();
    }

    public Page<Driver> drivers(int page, int size) {
        var rows = jdbc.sql("SELECT id, username FROM bus_management.drivers ORDER BY username, id LIMIT ? OFFSET ?")
                .params(size, (long) page * size).query(Driver.class).list();
        long count = jdbc.sql("SELECT count(*) FROM bus_management.drivers").query(Long.class).single();
        return Page.of(rows, page, size, count);
    }

    public Page<Trip> trips(long driverId, TripStatus status, int page, int size) {
        String filter = " WHERE t.driver_id = :driverId" + (status == null ? "" : " AND t.status = :status");
        var list = jdbc.sql(TRIPS + filter + " ORDER BY t.started_at DESC, t.id DESC LIMIT :size OFFSET :offset")
                .param("driverId", driverId).param("size", size).param("offset", (long) page * size);
        var count = jdbc.sql("SELECT count(*) FROM bus_management.trips t" + filter).param("driverId", driverId);
        if (status != null) {
            list.param("status", status.name());
            count.param("status", status.name());
        }
        return Page.of(list.query(TripRepository::toTrip).list(), page, size, count.query(Long.class).single());
    }

    public Optional<Trip> trip(long id, long driverId) {
        return jdbc.sql(TRIPS + " WHERE t.id = ? AND t.driver_id = ?")
                .params(id, driverId).query(TripRepository::toTrip).optional();
    }

    public Optional<Long> start(long assignmentId, long driverId, long busId, Instant now) {
        return jdbc.sql("""
                INSERT INTO bus_management.trips (assignment_id, driver_id, bus_id, registration_number, status, started_at)
                SELECT ?, ?, b.id, b.registration_number, 'IN_PROGRESS', ? FROM bus_management.buses b WHERE b.id = ?
                ON CONFLICT DO NOTHING RETURNING id
                """).params(assignmentId, driverId, now.atOffset(ZoneOffset.UTC), busId).query(Long.class).optional();
    }

    public void finish(long id, long driverId, TripStatus status, Instant now) {
        int changed = jdbc.sql("""
                UPDATE bus_management.trips
                SET status = ?, ended_at = GREATEST(started_at, ?)
                WHERE id = ? AND driver_id = ? AND status = 'IN_PROGRESS'
                """).params(status.name(), now.atOffset(ZoneOffset.UTC), id, driverId).update();
        // The UPDATE holds the trip row lock also used by position publishing.
        if (changed > 0) {
            jdbc.sql("DELETE FROM bus_management.trip_locations WHERE trip_id = ?").param(id).update();
        }
    }

    private static Trip toTrip(ResultSet rs, int index) throws SQLException {
        var ended = rs.getObject("ended_at", OffsetDateTime.class);
        return new Trip(rs.getLong("id"), rs.getLong("assignment_id"), rs.getLong("schedule_id"),
                rs.getLong("route_id"), rs.getString("route_code"), rs.getLong("bus_id"),
                rs.getString("registration_number"), rs.getObject("service_date", LocalDate.class),
                rs.getObject("starts_at", OffsetDateTime.class).toInstant(),
                rs.getObject("ends_at", OffsetDateTime.class).toInstant(), TripStatus.valueOf(rs.getString("status")),
                rs.getObject("started_at", OffsetDateTime.class).toInstant(), ended == null ? null : ended.toInstant());
    }
}
