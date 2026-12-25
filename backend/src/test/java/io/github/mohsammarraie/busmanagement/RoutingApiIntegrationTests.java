package io.github.mohsammarraie.busmanagement;

import io.github.mohsammarraie.busmanagement.routing.api.CreateRouteRequest;
import io.github.mohsammarraie.busmanagement.routing.api.CreateStopRequest;
import io.github.mohsammarraie.busmanagement.routing.api.UpdateRouteRequest;
import io.github.mohsammarraie.busmanagement.routing.api.UpdateStopRequest;
import io.github.mohsammarraie.busmanagement.routing.application.RouteService;
import io.github.mohsammarraie.busmanagement.routing.application.StopService;
import io.github.mohsammarraie.busmanagement.routing.domain.LocalizedText;
import io.github.mohsammarraie.busmanagement.routing.domain.Route;
import io.github.mohsammarraie.busmanagement.routing.domain.Stop;
import io.github.mohsammarraie.busmanagement.routing.persistence.RouteRepository;
import io.github.mohsammarraie.busmanagement.routing.persistence.StopRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.*;
import static org.hamcrest.Matchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "app.auth.client-secret=test-only")
@AutoConfigureMockMvc
@Import(PostgresTestConfiguration.class)
class RoutingApiIntegrationTests {
    private static final String STOPS = "/api/v1/stops";
    private static final String ROUTES = "/api/v1/routes";
    private static final LocalizedText SOURCE = new LocalizedText("Central", "Zentrum", "المركز");
    private static final LocalizedText DESTINATION = new LocalizedText("Station", "Bahnhof", "المحطة");
    @Autowired MockMvc mvc;
    @Autowired JsonMapper json;
    @Autowired StopRepository stops;
    @Autowired RouteRepository routes;
    @Autowired StopService stopService;
    @Autowired RouteService routeService;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactionManager;

    @BeforeEach
    void cleanSyntheticRoutingData() {
        // This is the disposable Testcontainers database, never the development Compose volume.
        routes.deleteAll();
        stops.deleteAllInBatch();
    }

    @Test
    void stopCrudPreservesTranslationsAndUsesItsOwnVersion() throws Exception {
        JsonNode created = body(write(post(STOPS), new CreateStopRequest(SOURCE, true))
                .andExpect(status().isCreated()).andExpect(header().string("Location", matchesPattern(STOPS + "/[0-9]+")))
                .andExpect(jsonPath("$", aMapWithSize(4))).andExpect(jsonPath("$.name.ar").value("المركز")));
        long id = created.path("id").asLong();
        assertThat(id).isPositive();
        assertThat(created.path("version").asLong()).isZero();
        mvc.perform(get(STOPS + "/" + id).with(admin())).andExpect(status().isOk())
                .andExpect(jsonPath("$.name.de").value("Zentrum")).andExpect(jsonPath("$.version").value(0));
        write(put(STOPS + "/" + id), new UpdateStopRequest(SOURCE, true, 0L))
                .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(0));
        write(put(STOPS + "/" + id), new UpdateStopRequest(new LocalizedText("Central 2", null, null), false, 0L))
                .andExpect(status().isOk()).andExpect(jsonPath("$.active").value(false)).andExpect(jsonPath("$.version").value(1));
        write(put(STOPS + "/" + id), new UpdateStopRequest(SOURCE, true, 0L))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STOP_VERSION_CONFLICT"));
        write(delete(STOPS + "/" + id).param("version", "0"), null)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STOP_VERSION_CONFLICT"));
        write(delete(STOPS + "/" + id).param("version", "1"), null)
                .andExpect(status().isNoContent()).andExpect(content().string(""));
        mvc.perform(get(STOPS + "/" + id).with(admin())).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("STOP_NOT_FOUND"));
    }

    @Test
    void routeCrudSwapsReplacesAndRemovesStopsWithoutDeletingReusableStops() throws Exception {
        long a = stop("Alpha");
        long b = stop("Beta");
        long c = stop("Gamma");
        long id = body(createRoute("R1", List.of(a, b)).andExpect(status().isCreated())
                .andExpect(header().string("Location", matchesPattern(ROUTES + "/[0-9]+")))
                .andExpect(jsonPath("$", aMapWithSize(7)))).path("id").asLong();
        assertOrder(id, a, b);
        updateRoute(id, "R1", List.of(b, a), 0).andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1));
        assertOrder(id, b, a);
        assertThat(stops.findById(a).orElseThrow().getVersion()).isZero();
        updateRoute(id, "R1", List.of(b, a), 1).andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1));
        updateRoute(id, "R1", List.of(a, c, b), 1).andExpect(status().isOk()).andExpect(jsonPath("$.version").value(2));
        assertOrder(id, a, c, b);
        updateRoute(id, "R1", List.of(c), 2).andExpect(status().isOk()).andExpect(jsonPath("$.version").value(3));
        assertOrder(id, c);
        updateRoute(id, "R2", List.of(), 3).andExpect(status().isOk()).andExpect(jsonPath("$.version").value(4));
        assertOrder(id);
        write(delete(ROUTES + "/" + id).param("version", "4"), null).andExpect(status().isNoContent());
        assertThat(stops.count()).isEqualTo(3);
        mvc.perform(get(ROUTES + "/" + id).with(admin())).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ROUTE_NOT_FOUND"));
    }

    @Test
    void deletingARouteRemovesOnlyItsOwnedLinksAndSharedStopsRemainProtected() throws Exception {
        long shared = stop("Shared");
        long first = body(createRoute("R1", List.of(shared))).path("id").asLong();
        long second = body(createRoute("R2", List.of(shared))).path("id").asLong();
        write(delete(ROUTES + "/" + first).param("version", "0"), null).andExpect(status().isNoContent());
        assertOrder(second, shared);
        write(delete(STOPS + "/" + shared).param("version", "0"), null)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STOP_IN_USE"))
                .andExpect(content().string(not(containsString("fk_route_stops"))));
        write(put(STOPS + "/" + shared), new UpdateStopRequest(new LocalizedText("Shared", null, null), false, 0L))
                .andExpect(status().isOk());
        mvc.perform(get(ROUTES + "/" + second).with(admin())).andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(0));
        write(delete(ROUTES + "/" + second).param("version", "0"), null).andExpect(status().isNoContent());
        write(delete(STOPS + "/" + shared).param("version", "1"), null).andExpect(status().isNoContent());
    }

    @Test
    void referencedRouteDeleteRollsBackItsLinkRemoval() throws Exception {
        long stopId = stop("Referenced");
        long id = body(createRoute("REF", List.of(stopId))).path("id").asLong();
        jdbc.execute("CREATE TABLE bus_management.route_api_reference_probe (route_id BIGINT REFERENCES bus_management.routes(id))");
        try {
            jdbc.update("INSERT INTO bus_management.route_api_reference_probe VALUES (?)", id);
            write(delete(ROUTES + "/" + id).param("version", "0"), null)
                    .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ROUTE_IN_USE"))
                    .andExpect(content().string(not(containsString("route_api_reference_probe"))));
            assertOrder(id, stopId);
        } finally {
            jdbc.execute("DROP TABLE bus_management.route_api_reference_probe");
        }
    }

    @Test
    void invalidReferencesDuplicateStopsAndDuplicateCodesNeverPartiallyChangeARoute() throws Exception {
        long a = stop("A");
        long b = stop("B");
        long id = body(createRoute("R1", List.of(a, b))).path("id").asLong();
        createRoute("R1", List.of()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ROUTE_CODE_CONFLICT"))
                .andExpect(content().string(not(containsString("uq_routes"))));
        createRoute("DUP", List.of(a, a)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ROUTE_STOPS_INVALID"));
        createRoute("MISSING", List.of(Long.MAX_VALUE)).andExpect(status().isBadRequest());
        long other = body(createRoute("R2", List.of(b))).path("id").asLong();
        updateRoute(id, "R2", List.of(b, a), 0).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ROUTE_CODE_CONFLICT"));
        updateRoute(id, "CHANGED", List.of(a, a), 0).andExpect(status().isBadRequest());
        updateRoute(id, "CHANGED", List.of(Long.MAX_VALUE), 0).andExpect(status().isBadRequest());
        assertOrder(id, a, b);
        assertOrder(other, b);
        mvc.perform(get(ROUTES + "/" + id).with(admin())).andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("R1")).andExpect(jsonPath("$.version").value(0));
        assertThat(routes.count()).isEqualTo(2);
    }

    @Test
    void pageSearchIncludesAllNamesAndEscapesLiteralWildcards() throws Exception {
        stops.saveAndFlush(new Stop(SOURCE, true));
        stops.saveAndFlush(new Stop(new LocalizedText("Alpha", null, "ألفا"), true));
        stops.saveAndFlush(new Stop(new LocalizedText("Alpha", null, null), false));
        stops.saveAndFlush(new Stop(new LocalizedText("Literal %_\\", null, null), true));
        mvc.perform(get(STOPS).with(admin()).param("q", "  zentrum  "))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content[0].name.en").value("Central"));
        mvc.perform(get(STOPS).with(admin()).param("q", "ألفا"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(get(STOPS).with(admin()).param("q", "%_\\"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(get(STOPS).with(admin()).param("size", "1").param("page", "1").param("q", "alpha"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content[0].active").value(false))
                .andExpect(jsonPath("$.totalElements").value(2)).andExpect(jsonPath("$.totalPages").value(2));
        mvc.perform(get(STOPS).with(admin()).param("active", "false").param("sort", "id").param("direction", "desc"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content", hasSize(1)));
        createRoute("Z1", List.of()).andExpect(status().isCreated());
        createRoute("A1", List.of()).andExpect(status().isCreated());
        mvc.perform(get(ROUTES).with(admin()).param("q", "bahnhof").param("size", "1").param("page", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content[0].code").value("Z1"))
                .andExpect(jsonPath("$.totalElements").value(2));
        mvc.perform(get(ROUTES).with(admin()).param("q", "المركز"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content", hasSize(2)));
        mvc.perform(get(ROUTES).with(admin()).param("q", "z1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content", hasSize(1)));
        for (String path : List.of(STOPS, ROUTES)) {
            mvc.perform(get(path).with(admin()).param("page", "10000"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.content", empty()))
                    .andExpect(jsonPath("$.totalElements", greaterThan(0)));
            mvc.perform(get(path).with(admin()).param("q", "' OR 1=1 --"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"name\":null,\"active\":true}",
            "{\"name\":{\"de\":\"Zentrum\"},\"active\":true}",
            "{\"name\":{\"en\":\" Padded\"},\"active\":true}",
            "{\"name\":{\"en\":\"Central\",\"ar\":\"\"},\"active\":true}",
            "{\"name\":{\"en\":\"Central\",\"de\":\"A\\nB\"},\"active\":true}",
            "{\"name\":{\"en\":\"\\u00a0Padded\"},\"active\":true}",
            "{\"name\":{\"en\":\"Central\"}}"})
    void stopValidationProvidesNestedFieldCodes(String request) throws Exception {
        write(post(STOPS), request).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED")).andExpect(jsonPath("$.fields").isMap());
        assertThat(stops.count()).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"{", "{\"name\":{\"en\":123},\"active\":true}",
            "{\"name\":{\"en\":1.5},\"active\":true}",
            "{\"name\":{\"en\":true},\"active\":true}",
            "{\"name\":{\"en\":\"Central\",\"fr\":\"Centre\"},\"active\":true}",
            "{\"name\":{\"en\":\"Central\"},\"active\":\"true\"}",
            "{\"name\":{\"en\":\"Central\"},\"active\":true,\"id\":1}",
            "{\"name\":{\"en\":\"Central\"},\"active\":true,\"version\":0}"})
    void stopJsonRejectsUnknownAndServerManagedFieldsAndScalarCoercion(String request) throws Exception {
        write(post(STOPS), request).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        assertThat(stops.count()).isZero();
    }

    @Test
    void routeAndStopValidationBoundsVersionsAndStrictTypes() throws Exception {
        write(post(STOPS), new CreateStopRequest(new LocalizedText("x".repeat(513), null, null), true))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fields['name.en']", hasItem("TOO_LONG")));
        String valid = json.writeValueAsString(new CreateRouteRequest("R1", SOURCE, DESTINATION, true, List.of()));
        for (String request : List.of(valid.replace("R1", "lower"), valid.replace("R1", "X".repeat(33)),
                valid.replace("\"source\":{", "\"source\":{\"en\":null,\"extra\":0,"),
                valid.replace("\"stopIds\":[]", "\"stopIds\":null"),
                valid.replace("\"stopIds\":[]", "\"stopIds\":[null]"),
                valid.replace("\"stopIds\":[]", "\"stopIds\":[0]"),
                valid.replace("\"stopIds\":[]", "\"stopIds\":[1.5]"),
                valid.replace("\"stopIds\":[]", "\"stopIds\":[\"1\"]"),
                valid.replace("\"stopIds\":[]", "\"stopIds\":[],\"version\":0"))) {
            write(post(ROUTES), request).andExpect(status().isBadRequest());
        }
        List<Long> tooMany = new ArrayList<>();
        for (long i = 1; i <= 101; i++) tooMany.add(i);
        createRoute("LONG", tooMany).andExpect(status().isBadRequest()).andExpect(jsonPath("$.fields.stopIds", hasItem("TOO_MANY")));
        for (String path : List.of(STOPS, ROUTES)) {
            write(delete(path + "/1"), null).andExpect(status().isBadRequest());
            write(delete(path + "/1").param("version", "-1"), null).andExpect(status().isBadRequest());
            mvc.perform(get(path + "/0").with(admin())).andExpect(status().isBadRequest());
            mvc.perform(get(path + "/abc").with(admin())).andExpect(status().isBadRequest());
        }
        write(put(STOPS + "/1"), new CreateStopRequest(SOURCE, true)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.version", hasItem("REQUIRED")));
        write(put(ROUTES + "/1"), new CreateRouteRequest("R1", SOURCE, DESTINATION, true, List.of()))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fields.version", hasItem("REQUIRED")));
        write(put(STOPS + "/1"), new UpdateStopRequest(SOURCE, true, -1L)).andExpect(status().isBadRequest());
        updateRoute(1, "R1", List.of(), -1).andExpect(status().isBadRequest());
        updateRoute(Long.MAX_VALUE, "MISSING", List.of(), 0).andExpect(status().isNotFound());
        write(put(STOPS + "/" + Long.MAX_VALUE), new UpdateStopRequest(SOURCE, true, 0L)).andExpect(status().isNotFound());
        assertThat(stops.count()).isZero();
        assertThat(routes.count()).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"page=-1", "page=10001", "size=0", "size=101", "sort=version", "sort=bad.sql",
            "direction=sideways", "active=maybe", "page=abc", "size=2147483648"})
    void queryBoundsApplyToBothResources(String query) throws Exception {
        String[] parts = query.split("=");
        for (String path : List.of(STOPS, ROUTES)) {
            mvc.perform(get(path).with(admin()).param(parts[0], parts[1]))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"DRIVER", "PASSENGER"})
    void onlyAdminsCanUseAnyRoutingEndpoint(String role) throws Exception {
        for (String path : List.of(STOPS, ROUTES)) {
            for (var request : List.of(get(path), get(path + "/1"), post(path), put(path + "/1"), delete(path + "/1"))) {
                mvc.perform(request.with(oidcLogin().authorities(new SimpleGrantedAuthority("ROLE_" + role))).with(validCsrf()))
                        .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
            }
        }
    }

    @Test
    void anonymousReadsAndAdminWritesWithoutCsrfAreRejected() throws Exception {
        for (String path : List.of(STOPS, ROUTES)) {
            mvc.perform(get(path)).andExpect(status().isUnauthorized());
            write(post(path), null, false).andExpect(status().isForbidden());
            write(put(path + "/1"), null, false).andExpect(status().isForbidden());
            write(delete(path + "/1").param("version", "0"), null, false).andExpect(status().isForbidden());
        }
    }

    @Test
    @WithMockUser(roles = "PASSENGER")
    void servicesAlsoEnforceAdminForNonHttpCallers() {
        assertThatThrownBy(() -> stopService.get(1)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> stopService.create(SOURCE, true)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> routeService.list(0, 20, "code", "asc", null, null)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> routeService.create("DENIED", SOURCE, DESTINATION, true, List.of())).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void staleOrderingCannotOverwriteANewerEditOrDeleteTheRoute() throws Exception {
        long a = stop("A");
        long b = stop("B");
        long id = body(createRoute("R1", List.of(a, b))).path("id").asLong();
        updateRoute(id, "R1", List.of(b, a), 0).andExpect(status().isOk());
        updateRoute(id, "R1", List.of(a, b), 0).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROUTE_VERSION_CONFLICT"));
        write(delete(ROUTES + "/" + id).param("version", "0"), null).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROUTE_VERSION_CONFLICT"));
        assertOrder(id, b, a);
    }

    @Test
    void simultaneousOrderEditsReturnOneSuccessAndOneConflict() throws Exception {
        long a = stop("A");
        long b = stop("B");
        long c = stop("C");
        long id = body(createRoute("R1", List.of(a, b, c))).path("id").asLong();
        CyclicBarrier start = new CyclicBarrier(2);
        try (var executor = Executors.newFixedThreadPool(2)) {
            Callable<Integer> first = () -> {
                start.await(10, TimeUnit.SECONDS);
                return updateRoute(id, "R1", List.of(b, a, c), 0).andReturn().getResponse().getStatus();
            };
            Callable<Integer> second = () -> {
                start.await(10, TimeUnit.SECONDS);
                return updateRoute(id, "R1", List.of(c, b, a), 0).andReturn().getResponse().getStatus();
            };
            var x = executor.submit(first);
            var y = executor.submit(second);
            assertThat(List.of(x.get(15, TimeUnit.SECONDS), y.get(15, TimeUnit.SECONDS))).containsExactlyInAnyOrder(200, 409);
        }
        JsonNode response = body(mvc.perform(get(ROUTES + "/" + id).with(admin())));
        assertThat(response.path("version").asLong()).isEqualTo(1);
        List<Long> order = json.readValue(response.path("stopIds").toString(), new tools.jackson.core.type.TypeReference<List<Long>>() {});
        assertThat(order).isIn(List.of(b, a, c), List.of(c, b, a));
    }

    @Test
    void noOpRouteMutationStillChecksVersionAtCommit() throws Exception {
        long id = body(createRoute("NO-OP", List.of())).path("id").asLong();
        CountDownLatch loaded = new CountDownLatch(1);
        CountDownLatch edited = new CountDownLatch(1);
        try (var executor = Executors.newSingleThreadExecutor()) {
            var noOp = executor.submit(() -> {
                try {
                    new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                        Route route = routes.findForMutation(id).orElseThrow();
                        route.changeDetails("NO-OP", SOURCE, DESTINATION, true, List.of());
                        loaded.countDown();
                        try {
                            if (!edited.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Edit timed out");
                        } catch (InterruptedException exception) {
                            Thread.currentThread().interrupt();
                            throw new IllegalStateException(exception);
                        }
                    });
                    return false;
                } catch (OptimisticLockingFailureException conflict) {
                    return true;
                }
            });
            assertThat(loaded.await(10, TimeUnit.SECONDS)).isTrue();
            try {
                updateRoute(id, "CHANGED", List.of(), 0).andExpect(status().isOk());
            } finally {
                edited.countDown();
            }
            assertThat(noOp.get(15, TimeUnit.SECONDS)).isTrue();
        }
    }

    private long stop(String name) { return stops.saveAndFlush(new Stop(new LocalizedText(name, null, null), true)).getId(); }

    private ResultActions createRoute(String code, List<Long> ids) throws Exception {
        return write(post(ROUTES), new CreateRouteRequest(code, SOURCE, DESTINATION, true, ids));
    }

    private ResultActions updateRoute(long id, String code, List<Long> ids, long version) throws Exception {
        return write(put(ROUTES + "/" + id), new UpdateRouteRequest(code, SOURCE, DESTINATION, true, ids, version));
    }

    private void assertOrder(long id, Long... ids) throws Exception {
        JsonNode response = body(mvc.perform(get(ROUTES + "/" + id).with(admin())).andExpect(status().isOk()));
        assertThat(json.readValue(response.path("stopIds").toString(), Long[].class)).containsExactly(ids);
        assertThat(jdbc.queryForList("SELECT stop_id FROM bus_management.route_stops WHERE route_id = ? ORDER BY position", Long.class, id))
                .containsExactly(ids);
    }

    private ResultActions write(MockHttpServletRequestBuilder request, Object value) throws Exception {
        return write(request, value, true);
    }

    private ResultActions write(MockHttpServletRequestBuilder request, Object value, boolean csrf) throws Exception {
        request.with(admin()).contentType(MediaType.APPLICATION_JSON);
        if (csrf) request.with(validCsrf());
        if (value != null) request.content(value instanceof String text ? text : json.writeValueAsString(value));
        return mvc.perform(request);
    }

    private JsonNode body(ResultActions response) throws Exception {
        return json.readTree(response.andReturn().getResponse().getContentAsString());
    }

    private RequestPostProcessor admin() { return oidcLogin().authorities(new SimpleGrantedAuthority("ROLE_ADMIN")); }

    private RequestPostProcessor validCsrf() throws Exception {
        var cookie = mvc.perform(get("/api/auth/csrf")).andReturn().getResponse().getCookie("XSRF-TOKEN");
        assertThat(cookie).isNotNull();
        return request -> {
            request.setCookies(cookie);
            request.addHeader("X-XSRF-TOKEN", cookie.getValue());
            return request;
        };
    }
}
