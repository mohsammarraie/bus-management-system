package io.github.mohsammarraie.busmanagement;

import jakarta.servlet.http.Cookie;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "app.auth.client-secret=test-only")
@AutoConfigureMockMvc
@Import(PostgresTestConfiguration.class)
class TripLifecycleIntegrationTests {
    private static final String PROFILE = "/api/v1/driver/profile";
    private static final String ASSIGNMENTS = "/api/v1/driver/assignments";
    private static final String ADMIN_ASSIGNMENTS = "/api/v1/schedule-assignments";
    private static final String TRIPS = "/api/v1/driver/trips";
    private static final String DRIVERS = "/api/v1/drivers";
    private static final RequestPostProcessor ADMIN = user("ADMIN", "admin", "ops");
    private static final RequestPostProcessor DRIVER = user("DRIVER", "driver-a", "driver");
    private static final RequestPostProcessor OTHER = user("DRIVER", "driver-b", "other");
    private static final RequestPostProcessor PASSENGER = user("PASSENGER", "passenger", "passenger");

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired JsonMapper json;
    @MockitoBean Clock clock;
    private Cookie csrf;
    private long route;
    private long first;
    private long last;
    private long bus;
    private long spare;

    @BeforeEach
    void setUp() throws Exception {
        jdbc.execute("""
                TRUNCATE bus_management.trips, bus_management.schedule_assignments, bus_management.drivers,
                         bus_management.schedule_stops, bus_management.schedules, bus_management.route_stops,
                         bus_management.routes, bus_management.stops, bus_management.buses
                """);
        first = id("INSERT INTO bus_management.stops (name_en) VALUES ('Central') RETURNING id");
        last = id("INSERT INTO bus_management.stops (name_en) VALUES ('Airport') RETURNING id");
        route = id("INSERT INTO bus_management.routes (code, source_en, destination_en) VALUES ('T1', 'Central', 'Airport') RETURNING id");
        jdbc.update("INSERT INTO bus_management.route_stops VALUES (?, 0, ?), (?, 1, ?)", route, first, route, last);
        bus = id("INSERT INTO bus_management.buses (registration_number, capacity) VALUES ('TRIP-BUS-00000000000000001', 35) RETURNING id");
        spare = id("INSERT INTO bus_management.buses (registration_number, capacity) VALUES ('TRIP-SPARE', 40) RETURNING id");
        csrf = mvc.perform(get("/api/auth/csrf")).andReturn().getResponse().getCookie("XSRF-TOKEN");
        assertThat(csrf).isNotNull();
        time("2027-01-15T20:30:00Z");
    }

    @Test
    void roleCsrfAndOwnershipBoundariesApplyToProfilesBookingsAndTrips() throws Exception {
        mvc.perform(get(ASSIGNMENTS)).andExpect(status().isUnauthorized());
        mvc.perform(write(put(PROFILE), PASSENGER)).andExpect(status().isForbidden());
        mvc.perform(put(PROFILE).with(DRIVER)).andExpect(status().isForbidden());
        mvc.perform(get(ASSIGNMENTS).with(ADMIN)).andExpect(status().isForbidden());
        mvc.perform(get(DRIVERS).with(DRIVER)).andExpect(status().isForbidden());
        mvc.perform(get(ASSIGNMENTS).with(DRIVER)).andExpect(jsonPath("$.totalElements").value(0));
        long driver = register(DRIVER);
        assertThat(register(user("DRIVER", "driver-a", "renamed"))).isEqualTo(driver);
        register(OTHER);
        mvc.perform(get(DRIVERS).with(ADMIN).param("size", "1")).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2)).andExpect(jsonPath("$.content.length()").value(1));
        long booking = booking(bus, "23:40", "00:20", 1);
        mvc.perform(write(put(adminBooking(booking) + "/driver"), ADMIN)
                        .contentType("application/json").content("{\"version\":0}"))
                .andExpect(status().isBadRequest());
        assign(booking, Long.MAX_VALUE, 0).andExpect(status().isNotFound());
        assign(booking, driver, 0).andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(1)).andExpect(jsonPath("$.driverUsername").value("renamed"));
        assign(booking, null, 0).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ASSIGNMENT_VERSION_CONFLICT"));
        assign(booking, null, 1).andExpect(status().isOk()).andExpect(jsonPath("$.driverId").isEmpty());
        assign(booking, driver, 2).andExpect(status().isOk());

        mvc.perform(get(ASSIGNMENTS).with(OTHER)).andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get(ASSIGNMENTS).with(DRIVER).param("serviceDate", "2027-01-15"))
                .andExpect(jsonPath("$.content[0].id").value(booking));
        mvc.perform(get(driverBooking(booking)).with(DRIVER))
                .andExpect(jsonPath("$.earliestStart").value("2027-01-15T20:10:00Z"))
                .andExpect(jsonPath("$.stopTimes[1].dayOffset").value(1));
        mvc.perform(get(driverBooking(booking)).with(OTHER)).andExpect(status().isNotFound());
        mvc.perform(write(post(startPath(booking)), OTHER)).andExpect(status().isNotFound());
        mvc.perform(post(startPath(booking)).with(DRIVER)).andExpect(status().isForbidden());
        long trip = start(booking, DRIVER);
        mvc.perform(get(TRIPS + "/" + trip).with(OTHER)).andExpect(status().isNotFound());
        mvc.perform(write(post(TRIPS + "/" + trip + "/complete"), OTHER)).andExpect(status().isNotFound());
        mvc.perform(get(TRIPS).with(OTHER)).andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get(TRIPS).with(DRIVER).param("status", "IN_PROGRESS"))
                .andExpect(jsonPath("$.content[0].id").value(trip));
    }

    @Test
    void startWindowUsesTheDatedOvernightBookingAndDuplicateActionsRemainIdempotent() throws Exception {
        long booking = booking(bus, "23:40", "00:20", 1);
        assign(booking, register(DRIVER), 0).andExpect(status().isOk());
        for (String instant : List.of("2027-01-14T20:40:00Z", "2027-01-15T20:09:59.999999Z", "2027-01-15T21:20:00Z")) {
            time(instant);
            mvc.perform(write(post(startPath(booking)), DRIVER)).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("TRIP_OUTSIDE_START_WINDOW"));
        }
        time("2027-01-15T20:10:00Z");
        jdbc.update("UPDATE bus_management.buses SET active = false WHERE id = ?", bus);
        mvc.perform(write(post(startPath(booking)), DRIVER)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BUS_INACTIVE"));
        jdbc.update("UPDATE bus_management.buses SET active = true WHERE id = ?", bus);
        long trip = start(booking, DRIVER);

        assign(booking, null, 1).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ASSIGNMENT_IN_USE"));
        mvc.perform(write(put(adminBooking(booking)), ADMIN).contentType("application/json")
                        .content("{\"busId\":%d,\"serviceDate\":\"2027-01-15\",\"version\":1}".formatted(spare)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ASSIGNMENT_IN_USE"));
        mvc.perform(write(delete(adminBooking(booking)).param("version", "1"), ADMIN))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ASSIGNMENT_IN_USE"));
        jdbc.update("UPDATE bus_management.buses SET active = false, registration_number = 'RENAMED' WHERE id = ?", bus);
        time("2027-01-16T08:00:00Z");
        for (int attempt = 0; attempt < 2; attempt++) {
            mvc.perform(write(post(TRIPS + "/" + trip + "/complete"), DRIVER))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("COMPLETED"))
                    .andExpect(jsonPath("$.endedAt").value("2027-01-16T08:00:00Z"))
                    .andExpect(jsonPath("$.registrationNumber").value("TRIP-BUS-00000000000000001"));
            time("2027-01-16T08:05:00Z");
        }
        mvc.perform(write(post(TRIPS + "/" + trip + "/cancel"), DRIVER))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TRIP_STATE_CONFLICT"));
        assertThat(start(booking, DRIVER)).isEqualTo(trip);
        mvc.perform(get(TRIPS).with(DRIVER).param("status", "IN_PROGRESS")).andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void concurrentDuplicateStartsReturnTheSameTripAndOppositeEndActionsHaveOneWinner() throws Exception {
        long booking = booking(bus, "23:40", "00:20", 1);
        assign(booking, register(DRIVER), 0).andExpect(status().isOk());
        var starts = race(() -> call(post(startPath(booking)), DRIVER), () -> call(post(startPath(booking)), DRIVER));
        assertThat(starts).extracting(MockHttpServletResponse::getStatus).containsExactly(200, 200);
        long trip = responseId(starts.getFirst());
        assertThat(responseId(starts.getLast())).isEqualTo(trip);
        var ends = race(() -> call(post(TRIPS + "/" + trip + "/complete"), DRIVER),
                        () -> call(post(TRIPS + "/" + trip + "/cancel"), DRIVER));
        assertThat(ends).extracting(MockHttpServletResponse::getStatus).containsExactlyInAnyOrder(200, 409);
        assertThat(json.readTree(ends.stream().filter(r -> r.getStatus() == 409).findFirst().orElseThrow().getContentAsString())
                .get("code").asString()).isEqualTo("TRIP_STATE_CONFLICT");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bus_management.trips WHERE ended_at IS NOT NULL", Long.class))
                .isEqualTo(1);
    }

    @Test
    void concurrentStartsForOneDriverAndOverrunningTripsForOneBusAreRejected() throws Exception {
        long firstBooking = booking(bus, "23:10", "23:30", 0);
        long secondBooking = booking(spare, "23:10", "23:30", 0);
        long nextBooking = booking(bus, "23:40", "00:20", 1);
        long driver = register(DRIVER);
        assign(firstBooking, driver, 0).andExpect(status().isOk());
        assign(secondBooking, driver, 0).andExpect(status().isOk());
        assign(nextBooking, register(OTHER), 0).andExpect(status().isOk());
        time("2027-01-15T20:15:00Z");
        var starts = race(() -> call(post(startPath(firstBooking)), DRIVER), () -> call(post(startPath(secondBooking)), DRIVER));
        assertThat(starts).extracting(MockHttpServletResponse::getStatus).containsExactlyInAnyOrder(200, 409);
        var conflict = starts.stream().filter(r -> r.getStatus() == 409).findFirst().orElseThrow();
        assertThat(json.readTree(conflict.getContentAsString()).get("code").asString()).isEqualTo("ACTIVE_TRIP_CONFLICT");
        if (starts.getFirst().getStatus() == 409) {
            long spareTrip = responseId(starts.getLast());
            mvc.perform(write(post(TRIPS + "/" + spareTrip + "/cancel"), DRIVER)).andExpect(status().isOk());
            start(firstBooking, DRIVER);
        }
        time("2027-01-15T20:40:00Z");
        mvc.perform(write(post(startPath(nextBooking)), OTHER)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ACTIVE_TRIP_CONFLICT"));
        long running = start(firstBooking, DRIVER);
        mvc.perform(write(post(TRIPS + "/" + running + "/cancel"), DRIVER)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
        start(nextBooking, OTHER);
    }

    private long booking(long busId, String start, String end, int offset) throws Exception {
        long schedule = responseId(mvc.perform(write(post("/api/v1/schedules"), ADMIN).contentType("application/json").content("""
                {"routeId":%d,"active":true,"stopTimes":[{"stopId":%d,"time":"%s","dayOffset":0},
                    {"stopId":%d,"time":"%s","dayOffset":%d}]}
                """.formatted(route, first, start, last, end, offset))).andExpect(status().isCreated()).andReturn().getResponse());
        return responseId(mvc.perform(write(post(ADMIN_ASSIGNMENTS), ADMIN).contentType("application/json")
                        .content("{\"scheduleId\":%d,\"busId\":%d,\"serviceDate\":\"2027-01-15\"}".formatted(schedule, busId)))
                .andExpect(status().isCreated()).andReturn().getResponse());
    }

    private org.springframework.test.web.servlet.ResultActions assign(long booking, Long driver, long version) throws Exception {
        return mvc.perform(write(put(adminBooking(booking) + "/driver"), ADMIN).contentType("application/json")
                .content("{\"driverId\":%s,\"version\":%d}".formatted(driver, version)));
    }

    private long register(RequestPostProcessor user) throws Exception {
        return responseId(mvc.perform(write(put(PROFILE), user)).andExpect(status().isOk()).andReturn().getResponse());
    }

    private long start(long booking, RequestPostProcessor user) throws Exception {
        return responseId(mvc.perform(write(post(startPath(booking)), user)).andExpect(status().isOk()).andReturn().getResponse());
    }

    private MockHttpServletResponse call(MockHttpServletRequestBuilder request, RequestPostProcessor user) throws Exception {
        return mvc.perform(write(request, user)).andReturn().getResponse();
    }

    private List<MockHttpServletResponse> race(Callable<MockHttpServletResponse> a, Callable<MockHttpServletResponse> b)
            throws Exception {
        var barrier = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(() -> { barrier.await(10, TimeUnit.SECONDS); return a.call(); });
            var second = pool.submit(() -> { barrier.await(10, TimeUnit.SECONDS); return b.call(); });
            return List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS));
        }
    }

    private MockHttpServletRequestBuilder write(MockHttpServletRequestBuilder request, RequestPostProcessor user) {
        return request.with(user).cookie(csrf).header("X-XSRF-TOKEN", csrf.getValue());
    }

    private long responseId(MockHttpServletResponse response) throws Exception {
        return json.readTree(response.getContentAsString()).get("id").asLong();
    }

    private long id(String sql) {
        return jdbc.queryForObject(sql, Long.class);
    }

    private void time(String instant) {
        when(clock.instant()).thenReturn(Instant.parse(instant));
    }

    private static RequestPostProcessor user(String role, String subject, String username) {
        return request -> oidcLogin().authorities(new SimpleGrantedAuthority("ROLE_" + role))
                .idToken(token -> token.subject(subject).claim("preferred_username", username)).postProcessRequest(request);
    }

    private static String driverBooking(long id) { return ASSIGNMENTS + "/" + id; }
    private static String adminBooking(long id) { return ADMIN_ASSIGNMENTS + "/" + id; }
    private static String startPath(long id) { return driverBooking(id) + "/trips"; }
}
