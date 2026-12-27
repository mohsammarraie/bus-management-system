package io.github.mohsammarraie.busmanagement.reporting.persistence;

import io.github.mohsammarraie.busmanagement.reporting.api.TripReport;
import io.github.mohsammarraie.busmanagement.reporting.api.TripReportFilters;
import io.github.mohsammarraie.busmanagement.scheduling.api.ScheduleModels.Page;
import io.github.mohsammarraie.busmanagement.trips.api.TripModels.TripStatus;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class TripReportRepository {
    private static final String FROM = """
            FROM bus_management.trips t
            JOIN bus_management.schedule_assignments a ON a.id = t.assignment_id
            JOIN bus_management.schedules s ON s.id = a.schedule_id
            JOIN bus_management.drivers d ON d.id = t.driver_id
            WHERE TRUE
            """;

    private final JdbcClient jdbc;

    public TripReportRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Page<TripReport> list(TripReportFilters filters, int page, int size) {
        var from = new StringBuilder(FROM);
        Map<String, Object> parameters = new LinkedHashMap<>();
        addFilter(from, parameters, "AND a.service_date >= :fromDate", "fromDate", filters.from());
        addFilter(from, parameters, "AND a.service_date <= :toDate", "toDate", filters.to());
        addFilter(from, parameters, "AND s.route_id = :routeId", "routeId", filters.routeId());
        addFilter(from, parameters, "AND t.bus_id = :busId", "busId", filters.busId());
        addFilter(from, parameters, "AND t.driver_id = :driverId", "driverId", filters.driverId());
        addFilter(from, parameters, "AND t.status = :status", "status",
                filters.status() == null ? null : filters.status().name());
        var rows = jdbc.sql("""
                SELECT t.id, a.service_date, s.route_id, s.route_code, t.bus_id, t.registration_number,
                       t.driver_id, d.username, t.status, a.starts_at, a.ends_at, t.started_at, t.ended_at
                """ + from + "\nORDER BY a.service_date DESC, t.started_at DESC, t.id DESC LIMIT :size OFFSET :offset")
                .params(parameters).param("size", size).param("offset", (long) page * size)
                .query(TripReportRepository::toReport).list();
        long count = jdbc.sql("SELECT count(*) " + from).params(parameters).query(Long.class).single();
        return Page.of(rows, page, size, count);
    }

    private static void addFilter(StringBuilder sql, Map<String, Object> parameters, String condition,
                                  String parameter, Object value) {
        if (value == null) return;
        sql.append(condition).append('\n');
        parameters.put(parameter, value);
    }

    private static TripReport toReport(ResultSet row, int index) throws SQLException {
        var plannedStart = row.getObject("starts_at", OffsetDateTime.class).toInstant();
        var started = row.getObject("started_at", OffsetDateTime.class).toInstant();
        var ended = row.getObject("ended_at", OffsetDateTime.class);
        return new TripReport(row.getLong("id"), row.getObject("service_date", LocalDate.class),
                row.getLong("route_id"), row.getString("route_code"), row.getLong("bus_id"),
                row.getString("registration_number"), row.getLong("driver_id"), row.getString("username"),
                TripStatus.valueOf(row.getString("status")), plannedStart,
                row.getObject("ends_at", OffsetDateTime.class).toInstant(), started,
                ended == null ? null : ended.toInstant(), TripReport.Punctuality.of(plannedStart, started));
    }
}
