package io.github.mohsammarraie.busmanagement.tracking.persistence;

import io.github.mohsammarraie.busmanagement.routing.domain.LocalizedText;
import io.github.mohsammarraie.busmanagement.scheduling.api.ScheduleModels.Page;
import io.github.mohsammarraie.busmanagement.tracking.api.TrackingModels.ActiveTrip;
import io.github.mohsammarraie.busmanagement.tracking.api.TrackingModels.Position;
import io.github.mohsammarraie.busmanagement.trips.api.TripModels.TripStatus;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class TrackingRepository {
    public record OwnedTrip(TripStatus status, Instant startedAt) {}
    public record TripSnapshot(TripStatus status, Position position) {}

    private final JdbcClient jdbc;

    public TrackingRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<OwnedTrip> lockOwnedTrip(long tripId, String subject) {
        return jdbc.sql("""
                SELECT t.status, t.started_at
                FROM bus_management.trips t JOIN bus_management.drivers d ON d.id = t.driver_id
                WHERE t.id = ? AND d.subject = ? FOR UPDATE OF t
                """).params(tripId, subject)
                .query((rs, row) -> new OwnedTrip(status(rs), instant(rs, "started_at"))).optional();
    }

    public Optional<Position> position(long tripId) {
        return jdbc.sql("SELECT * FROM bus_management.trip_locations WHERE trip_id = ?")
                .param(tripId).query((rs, row) -> toPosition(rs)).optional();
    }

    public void save(long tripId, Position fix) {
        jdbc.sql("""
                INSERT INTO bus_management.trip_locations
                    (trip_id, latitude, longitude, accuracy_meters, captured_at, received_at)
                VALUES (?, ?, ?, ?, ?, ?)
                ON CONFLICT (trip_id) DO UPDATE SET latitude = EXCLUDED.latitude, longitude = EXCLUDED.longitude,
                    accuracy_meters = EXCLUDED.accuracy_meters, captured_at = EXCLUDED.captured_at,
                    received_at = EXCLUDED.received_at
                """).params(tripId, fix.latitude(), fix.longitude(), fix.accuracyMeters(),
                        fix.capturedAt().atOffset(ZoneOffset.UTC), fix.receivedAt().atOffset(ZoneOffset.UTC)).update();
    }

    public Page<ActiveTrip> activeTrips(int page, int size) {
        var rows = jdbc.sql("""
                SELECT t.id, s.route_code, t.registration_number, destination.name_en, destination.name_de,
                       destination.name_ar, a.starts_at, a.ends_at, loc.captured_at
                FROM bus_management.trips t
                JOIN bus_management.schedule_assignments a ON a.id = t.assignment_id
                JOIN bus_management.schedules s ON s.id = a.schedule_id
                LEFT JOIN LATERAL (
                    SELECT name_en, name_de, name_ar FROM bus_management.schedule_stops
                    WHERE schedule_id = s.id ORDER BY position DESC LIMIT 1
                ) destination ON true
                LEFT JOIN bus_management.trip_locations loc ON loc.trip_id = t.id
                WHERE t.status = 'IN_PROGRESS'
                ORDER BY t.started_at DESC, t.id DESC LIMIT ? OFFSET ?
                """).params(size, (long) page * size).query(TrackingRepository::toActiveTrip).list();
        long count = jdbc.sql("SELECT count(*) FROM bus_management.trips WHERE status = 'IN_PROGRESS'")
                .query(Long.class).single();
        return Page.of(rows, page, size, count);
    }

    public Optional<TripSnapshot> snapshot(long tripId) {
        return jdbc.sql("""
                SELECT t.status, loc.* FROM bus_management.trips t
                LEFT JOIN bus_management.trip_locations loc ON loc.trip_id = t.id AND t.status = 'IN_PROGRESS'
                WHERE t.id = ?
                """).param(tripId).query((rs, row) ->
                    new TripSnapshot(status(rs), rs.getObject("trip_id") == null ? null : toPosition(rs))).optional();
    }

    private static ActiveTrip toActiveTrip(ResultSet rs, int row) throws SQLException {
        var destination = new LocalizedText(rs.getString("name_en"), rs.getString("name_de"), rs.getString("name_ar"));
        return new ActiveTrip(rs.getLong("id"), rs.getString("route_code"), rs.getString("registration_number"),
                destination, instant(rs, "starts_at"), instant(rs, "ends_at"), instant(rs, "captured_at"));
    }

    private static Position toPosition(ResultSet rs) throws SQLException {
        return new Position(rs.getDouble("latitude"), rs.getDouble("longitude"), rs.getDouble("accuracy_meters"),
                instant(rs, "captured_at"), instant(rs, "received_at"));
    }

    private static TripStatus status(ResultSet rs) throws SQLException {
        return TripStatus.valueOf(rs.getString("status"));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        var value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }
}
