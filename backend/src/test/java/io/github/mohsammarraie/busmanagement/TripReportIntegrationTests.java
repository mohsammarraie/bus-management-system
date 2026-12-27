package io.github.mohsammarraie.busmanagement;

import io.github.mohsammarraie.busmanagement.reporting.api.TripReportFilters;
import io.github.mohsammarraie.busmanagement.reporting.application.TripReportService;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import static io.github.mohsammarraie.busmanagement.reporting.api.TripReport.Punctuality.ON_TIME;
import static io.github.mohsammarraie.busmanagement.reporting.api.TripReport.Punctuality.of;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "app.auth.client-secret=test-only")
@AutoConfigureMockMvc
@Import(PostgresTestConfiguration.class)
@Transactional
class TripReportIntegrationTests {
    private static final String REPORT = "/api/v1/reports/trips";
    private static final String FIRST_DATE = "2027-01-15";
    private static final String SECOND_DATE = "2027-01-16";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired TripReportService service;

    private long route;
    private long bus;
    private long driver;
    private long completed;
    private long cancelled;
    private long active;

    @BeforeEach
    void seed() {
        route = insert("INSERT INTO bus_management.routes (code, source_en, destination_en) VALUES ('RPT-A', 'North', 'South') RETURNING id");
        long secondRoute = insert("INSERT INTO bus_management.routes (code, source_en, destination_en) VALUES ('RPT-B', 'South', 'West') RETURNING id");
        long schedule = timetable(route, "RPT-A");
        long secondSchedule = timetable(secondRoute, "RPT-B");
        bus = insert("INSERT INTO bus_management.buses (registration_number, capacity) VALUES ('REPORT-BUS', 30) RETURNING id");
        long secondBus = insert("INSERT INTO bus_management.buses (registration_number, capacity) VALUES ('REPORT-SPARE', 40) RETURNING id");
        driver = insert("INSERT INTO bus_management.drivers (subject, username) VALUES ('report-subject', 'report-driver') RETURNING id");
        long secondDriver = insert("INSERT INTO bus_management.drivers (subject, username) VALUES ('report-other-subject', 'report-other') RETURNING id");

        completed = trip(schedule, bus, driver, FIRST_DATE, "REPORT-BUS", "COMPLETED", -600);
        cancelled = trip(secondSchedule, secondBus, driver, SECOND_DATE, "REPORT-SPARE", "CANCELLED", 601);
        active = trip(schedule, bus, secondDriver, SECOND_DATE, "REPORT-BUS", "IN_PROGRESS", -601);
        jdbc.update("UPDATE bus_management.routes SET code = 'RPT-RENAMED' WHERE id = ?", route);
        jdbc.update("UPDATE bus_management.buses SET registration_number = 'REPORT-RENAMED' WHERE id = ?", bus);
    }

    @Test
    void reportUsesSnapshotsAndServiceDatesAndReturnsAllStatusesInDeterministicOrder() throws Exception {
        mvc.perform(adminReport()).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.content[0].id").value(cancelled))
                .andExpect(jsonPath("$.content[0].status").value("CANCELLED"))
                .andExpect(jsonPath("$.content[0].punctuality").value("LATE"))
                .andExpect(jsonPath("$.content[1].id").value(active))
                .andExpect(jsonPath("$.content[1].status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.content[1].endedAt").isEmpty())
                .andExpect(jsonPath("$.content[1].punctuality").value("EARLY"))
                .andExpect(jsonPath("$.content[2].id").value(completed))
                .andExpect(jsonPath("$.content[2].status").value("COMPLETED"))
                .andExpect(jsonPath("$.content[2].routeCode").value("RPT-A"))
                .andExpect(jsonPath("$.content[2].registrationNumber").value("REPORT-BUS"))
                .andExpect(jsonPath("$.content[2].driverUsername").value("report-driver"))
                .andExpect(jsonPath("$.content[2].subject").doesNotExist())
                .andExpect(jsonPath("$.content[2].serviceDate").value(FIRST_DATE))
                .andExpect(jsonPath("$.content[2].plannedStart").value("2027-01-15T22:40:00Z"))
                .andExpect(jsonPath("$.content[2].endedAt").value("2027-01-15T23:30:00Z"))
                .andExpect(jsonPath("$.content[2].punctuality").value("ON_TIME"));
    }

    @Test
    void eachFilterNarrowsTheReportAndCombinedFiltersPageTheSameResult() throws Exception {
        expectCount("from", SECOND_DATE, 2);
        expectCount("to", FIRST_DATE, 1);
        expectCount("routeId", String.valueOf(route), 2);
        expectCount("busId", String.valueOf(bus), 2);
        expectCount("driverId", String.valueOf(driver), 2);
        expectCount("status", "IN_PROGRESS", 1);
        expectCount("busId", String.valueOf(Long.MAX_VALUE), 0);

        mvc.perform(adminReport().param("from", FIRST_DATE).param("to", SECOND_DATE)
                        .param("routeId", String.valueOf(route)).param("busId", String.valueOf(bus))
                        .param("size", "1").param("page", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].id").value(completed));
        mvc.perform(adminReport().param("from", FIRST_DATE).param("to", FIRST_DATE)
                        .param("routeId", String.valueOf(route)).param("busId", String.valueOf(bus))
                        .param("driverId", String.valueOf(driver)).param("status", "COMPLETED"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(completed));
    }

    @Test
    void invalidDatesIdsStatusAndPageBoundsReturnBadRequest() throws Exception {
        mvc.perform(adminReport().param("from", SECOND_DATE).param("to", FIRST_DATE))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.fields.dateRangeValid[0]").value("INVALID_DATE_RANGE"));
        for (var request : List.of(adminReport().param("from", "not-a-date"), adminReport().param("to", "1999-12-31"),
                adminReport().param("routeId", "0"), adminReport().param("busId", "garbage"),
                adminReport().param("driverId", "-1"), adminReport().param("status", "UNKNOWN"),
                adminReport().param("page", "10001"), adminReport().param("size", "101"))) {
            mvc.perform(request).andExpect(status().isBadRequest());
        }
    }

    @Test
    void reportRequiresAnAdminSession() throws Exception {
        mvc.perform(get(REPORT)).andExpect(status().isUnauthorized());
        for (String role : List.of("DRIVER", "PASSENGER")) {
            mvc.perform(get(REPORT).with(user("report-reader").roles(role))).andExpect(status().isForbidden());
        }
    }

    @Test
    @WithMockUser(roles = "DRIVER")
    void serviceAlsoDeniesNonAdminCalls() {
        var filters = new TripReportFilters(null, null, null, null, null, null);
        assertThatThrownBy(() -> service.list(filters, 0, 20)).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void punctualityIncludesBothTenMinuteBoundaries() {
        var start = Instant.parse("2027-01-15T22:40:00Z");
        assertThat(of(start, start.minusSeconds(600))).isEqualTo(ON_TIME);
        assertThat(of(start, start.plusSeconds(600))).isEqualTo(ON_TIME);
    }

    private void expectCount(String key, String value, int count) throws Exception {
        mvc.perform(adminReport().param(key, value)).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(count));
    }

    private static MockHttpServletRequestBuilder adminReport() {
        return get(REPORT).with(user("report-admin").roles("ADMIN"));
    }

    private long timetable(long route, String code) {
        return insert("INSERT INTO bus_management.schedules (route_id, route_code, active) VALUES (?, ?, true) RETURNING id", route, code);
    }

    private long trip(long schedule, long bus, long driver, String date, String registration, String status, int deltaSeconds) {
        var start = OffsetDateTime.parse(date + "T22:40:00Z");
        var end = start.plusHours(1);
        long assignment = insert("""
                INSERT INTO bus_management.schedule_assignments
                    (schedule_id, bus_id, driver_id, service_date, starts_at, ends_at)
                VALUES (?, ?, ?, ?, ?, ?) RETURNING id
                """, schedule, bus, driver, LocalDate.parse(date), start, end);
        return insert("""
                INSERT INTO bus_management.trips
                    (assignment_id, driver_id, bus_id, registration_number, status, started_at, ended_at)
                VALUES (?, ?, ?, ?, ?, ?, ?) RETURNING id
                """, assignment, driver, bus, registration, status, start.plusSeconds(deltaSeconds),
                status.equals("IN_PROGRESS") ? null : end.minusMinutes(10));
    }

    private long insert(String statement, Object... parameters) {
        return jdbc.queryForObject(statement, Long.class, parameters);
    }
}
