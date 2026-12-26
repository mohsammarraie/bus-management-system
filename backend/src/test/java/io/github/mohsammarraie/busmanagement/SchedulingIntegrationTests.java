package io.github.mohsammarraie.busmanagement;

import io.github.mohsammarraie.busmanagement.scheduling.api.ScheduleModels.*;
import io.github.mohsammarraie.busmanagement.scheduling.application.SchedulingException;
import io.github.mohsammarraie.busmanagement.scheduling.application.SchedulingService;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import tools.jackson.databind.json.JsonMapper;

import static io.github.mohsammarraie.busmanagement.scheduling.application.SchedulingException.Reason.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "app.auth.client-secret=test-only")
@AutoConfigureMockMvc
@Import(PostgresTestConfiguration.class)
class SchedulingIntegrationTests {
    private static final String SCHEDULES = "/api/v1/schedules";
    private static final String ASSIGNMENTS = "/api/v1/schedule-assignments";
    private static final LocalDate DATE = LocalDate.of(2027, 1, 15);

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired JsonMapper json;
    @Autowired SchedulingService service;
    private long route;
    private long first;
    private long last;
    private long bus;
    private long spare;

    @BeforeEach
    void prepareExamples() {
        clearExamples();
        first = id("INSERT INTO bus_management.stops (name_en, name_ar) VALUES ('Central', 'المركز') RETURNING id");
        last = id("INSERT INTO bus_management.stops (name_en) VALUES ('Harbour') RETURNING id");
        route = id("INSERT INTO bus_management.routes (code, source_en, destination_en) VALUES ('R1', 'Central', 'Harbour') RETURNING id");
        jdbc.update("INSERT INTO bus_management.route_stops VALUES (?, 0, ?), (?, 1, ?)", route, first, route, last);
        bus = id("INSERT INTO bus_management.buses (registration_number, capacity) VALUES ('SCHEDULE-A', 30) RETURNING id");
        spare = id("INSERT INTO bus_management.buses (registration_number, capacity) VALUES ('SCHEDULE-B', 40) RETURNING id");
    }

    @AfterEach
    void clearExamples() {
        jdbc.update("DELETE FROM bus_management.schedule_assignments");
        jdbc.update("DELETE FROM bus_management.schedules");
        jdbc.update("DELETE FROM bus_management.route_stops");
        jdbc.update("DELETE FROM bus_management.routes");
        jdbc.update("DELETE FROM bus_management.stops");
        jdbc.update("DELETE FROM bus_management.buses");
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void timetableKeepsItsSnapshotAndSupportsVersionedUpdatesBeforeBooking() {
        var schedule = timetable("08:00", "09:00", 0);
        jdbc.update("UPDATE bus_management.stops SET name_en = 'Renamed' WHERE id = ?", first);
        jdbc.update("UPDATE bus_management.routes SET code = 'R2' WHERE id = ?", route);
        var original = service.schedule(schedule.id());
        assertThat(original.routeCode()).isEqualTo("R1");
        assertThat(original.stopTimes().getFirst().name().en()).isEqualTo("Central");

        var updated = service.updateSchedule(schedule.id(), new UpdateSchedule(true, times("08:10", "09:20", 0), 0L));
        assertThat(updated.version()).isEqualTo(1);
        assertThat(updated.routeCode()).isEqualTo("R2");
        assertThat(updated.stopTimes().getFirst().name().en()).isEqualTo("Renamed");
        assertThat(service.schedules(route, 0, 1).content()).containsExactly(updated);
        var booking = service.createAssignment(new CreateAssignment(updated.id(), bus, DATE));
        assertReason(() -> service.updateSchedule(schedule.id(), new UpdateSchedule(true, times("08:20", "09:20", 0), 1L)), SCHEDULE_IN_USE);
        assertReason(() -> service.deleteSchedule(schedule.id(), 1), SCHEDULE_IN_USE);
        var inactive = service.updateSchedule(schedule.id(), new UpdateSchedule(false, times("08:10", "09:20", 0), 1L));
        assertThat(inactive.active()).isFalse();
        assertThat(service.assignment(booking.id())).isEqualTo(booking);
        assertReason(() -> service.createAssignment(new CreateAssignment(updated.id(), bus, DATE.plusDays(1))), SCHEDULE_INACTIVE);
        service.deleteAssignment(booking.id(), 0);
        assertReason(() -> service.deleteSchedule(schedule.id(), 1), SCHEDULE_VERSION_CONFLICT);
        service.deleteSchedule(schedule.id(), 2);
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void overnightReservationBlocksTheNextDaysTouchingAndOverlappingBookings() {
        var night = timetable("23:40", "00:20", 1);
        var inside = timetable("00:05", "00:15", 0);
        var touching = timetable("00:20", "01:00", 0);
        var later = timetable("00:21", "01:05", 0);
        var booking = service.createAssignment(new CreateAssignment(night.id(), bus, DATE));
        assertThat(booking.startsAt().toString()).isEqualTo("2027-01-15T22:40:00Z");
        assertThat(booking.endsAt().toString()).isEqualTo("2027-01-15T23:20:00Z");
        var next = DATE.plusDays(1);
        assertReason(() -> service.createAssignment(new CreateAssignment(inside.id(), bus, next)), BUS_ASSIGNMENT_CONFLICT);
        assertReason(() -> service.createAssignment(new CreateAssignment(touching.id(), bus, next)), BUS_ASSIGNMENT_CONFLICT);
        service.createAssignment(new CreateAssignment(inside.id(), spare, next));
        service.createAssignment(new CreateAssignment(later.id(), bus, next));
        assertThat(service.assignments(next, bus, 0, 10).content()).extracting(Assignment::scheduleId)
                .containsExactly(later.id());
        assertThat(service.assignments(DATE, bus, 0, 10).content()).containsExactly(booking);
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void berlinBookingsUseSummerTimeAndRejectAmbiguousOrNonexistentStops() {
        var morning = timetable("08:00", "09:00", 0);
        var summer = service.createAssignment(new CreateAssignment(morning.id(), bus, LocalDate.of(2027, 7, 15)));
        assertThat(summer.timeZone()).isEqualTo("Europe/Berlin");
        assertThat(summer.startsAt().toString()).isEqualTo("2027-07-15T06:00:00Z");
        var transition = service.createSchedule(new CreateSchedule(route, true, List.of(
                new StopTime(first, "01:40", 0), new StopTime(last, "02:30", 0))));
        for (var date : List.of(LocalDate.of(2027, 3, 28), LocalDate.of(2027, 10, 31))) {
            assertReason(() -> service.createAssignment(new CreateAssignment(transition.id(), bus, date)), SERVICE_DATE_INVALID);
        }
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void reassignmentChecksBothTheTargetWindowAndLatestVersionAndReleasesTheOldBus() {
        var firstRun = timetable("08:00", "09:00", 0);
        var secondRun = timetable("08:15", "09:15", 0);
        var booking = service.createAssignment(new CreateAssignment(firstRun.id(), bus, DATE));
        var blocker = service.createAssignment(new CreateAssignment(secondRun.id(), spare, DATE));
        assertReason(() -> service.createAssignment(new CreateAssignment(firstRun.id(), spare, DATE)), SCHEDULE_DATE_CONFLICT);
        assertReason(() -> service.updateAssignment(booking.id(), new UpdateAssignment(spare, DATE, 0L)), BUS_ASSIGNMENT_CONFLICT);
        assertThat(service.assignment(booking.id())).isEqualTo(booking);
        service.deleteAssignment(blocker.id(), 0);
        var edited = service.updateAssignment(booking.id(), new UpdateAssignment(spare, DATE, 0L));
        assertThat(edited.version()).isEqualTo(1);
        assertThat(edited.busId()).isEqualTo(spare);
        service.createAssignment(new CreateAssignment(secondRun.id(), bus, DATE));
        assertReason(() -> service.deleteAssignment(edited.id(), 0), ASSIGNMENT_VERSION_CONFLICT);
        assertThat(service.assignment(edited.id())).isEqualTo(edited);
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void rejectsInactiveResourcesAndInvalidRouteOrderOrServiceTimes() {
        assertReason(() -> timetable("23:00", "01:00", 0), SCHEDULE_TIMES_INVALID);
        assertReason(() -> timetable("08:00", "08:00", 0), SCHEDULE_TIMES_INVALID);
        assertReason(() -> timetable("08:00", "08:00", 1), SCHEDULE_TIMES_INVALID);
        assertReason(() -> service.createSchedule(new CreateSchedule(route, true, List.of(
                new StopTime(last, "08:00", 0), new StopTime(first, "08:30", 0)))), SCHEDULE_STOPS_INVALID);
        assertThat(service.schedules(null, 0, 20).content()).isEmpty();
        var schedule = timetable("08:00", "09:00", 0);
        jdbc.update("UPDATE bus_management.buses SET active = false WHERE id = ?", bus);
        assertReason(() -> service.createAssignment(new CreateAssignment(schedule.id(), bus, DATE)), BUS_INACTIVE);
        jdbc.update("UPDATE bus_management.routes SET active = false WHERE id = ?", route);
        assertReason(() -> service.createAssignment(new CreateAssignment(schedule.id(), spare, DATE)), ROUTE_INACTIVE);
        assertReason(() -> timetable("08:00", "09:00", 0), ROUTE_INACTIVE);
    }

    @Test
    void competingBookingsForTheSameBusAcrossDifferentTimetablesReturnOneConflict() throws Exception {
        long a = createViaHttp("08:00", "09:00");
        long b = createViaHttp("08:15", "09:15");
        var barrier = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var results = List.of(a, b).stream().map(schedule -> pool.submit(() -> {
                barrier.await(10, TimeUnit.SECONDS);
                var response = mvc.perform(write(post(ASSIGNMENTS), new CreateAssignment(schedule, bus, DATE)))
                        .andReturn().getResponse();
                if (response.getStatus() == 409) {
                    assertThat(json.readTree(response.getContentAsString()).get("code").asString())
                            .isEqualTo("BUS_ASSIGNMENT_CONFLICT");
                }
                return response.getStatus();
            })).toList();
            assertThat(List.of(results.get(0).get(15, TimeUnit.SECONDS), results.get(1).get(15, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(201, 409);
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bus_management.schedule_assignments", Long.class)).isEqualTo(1);
    }

    @Test
    void adminCanCreateAndListBookingsWithCsrfAndOtherRolesAreDenied() throws Exception {
        mvc.perform(get(SCHEDULES)).andExpect(status().isUnauthorized());
        mvc.perform(get(ASSIGNMENTS).with(oidcLogin().authorities(new SimpleGrantedAuthority("ROLE_DRIVER"))))
                .andExpect(status().isForbidden());
        mvc.perform(post(SCHEDULES).with(admin()).contentType("application/json").content("{}"))
                .andExpect(status().isForbidden());
        mvc.perform(write(post(SCHEDULES), new CreateSchedule(route, true, times("7:00", "09:00", 0))))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        long id = createViaHttp("08:00", "09:00");
        mvc.perform(write(post(ASSIGNMENTS), new CreateAssignment(id, bus, DATE)))
                .andExpect(status().isCreated()).andExpect(header().exists("Location"))
                .andExpect(jsonPath("$.startsAt").value("2027-01-15T07:00:00Z"))
                .andExpect(jsonPath("$.registrationNumber").value("SCHEDULE-A"));
        mvc.perform(get(ASSIGNMENTS).param("serviceDate", DATE.toString()).with(admin()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(get(SCHEDULES + "/" + id).with(admin())).andExpect(status().isOk())
                .andExpect(jsonPath("$.stopTimes[0].name.de").isEmpty())
                .andExpect(jsonPath("$.stopTimes[0].name.ar").value("المركز"));
    }

    @Test
    @WithMockUser(roles = "PASSENGER")
    void servicesDenyDirectNonAdminCalls() {
        assertThatThrownBy(() -> service.schedules(null, 0, 20)).isInstanceOf(AccessDeniedException.class);
    }

    private long createViaHttp(String start, String end) throws Exception {
        var created = mvc.perform(write(post(SCHEDULES), new CreateSchedule(route, true, times(start, end, 0))))
                .andExpect(status().isCreated()).andReturn().getResponse();
        return json.readTree(created.getContentAsString()).get("id").asLong();
    }

    private Schedule timetable(String start, String end, int offset) {
        return service.createSchedule(new CreateSchedule(route, true, times(start, end, offset)));
    }

    private List<StopTime> times(String start, String end, int offset) {
        return List.of(new StopTime(first, start, 0), new StopTime(last, end, offset));
    }

    private long id(String sql) {
        return jdbc.queryForObject(sql, Long.class);
    }

    private void assertReason(ThrowingCallable action, SchedulingException.Reason reason) {
        assertThatExceptionOfType(SchedulingException.class).isThrownBy(action)
                .satisfies(error -> assertThat(error.reason()).isEqualTo(reason));
    }

    private RequestPostProcessor admin() {
        return oidcLogin().authorities(new SimpleGrantedAuthority("ROLE_ADMIN"));
    }

    private MockHttpServletRequestBuilder write(MockHttpServletRequestBuilder request, Object data) throws Exception {
        var cookie = mvc.perform(get("/api/auth/csrf")).andReturn().getResponse().getCookie("XSRF-TOKEN");
        assertThat(cookie).isNotNull();
        return request.with(admin()).cookie(cookie).header("X-XSRF-TOKEN", cookie.getValue())
                .contentType("application/json").content(json.writeValueAsString(data));
    }
}
