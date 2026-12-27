package io.github.mohsammarraie.busmanagement;

import io.github.mohsammarraie.busmanagement.routing.domain.LocalizedText;
import io.github.mohsammarraie.busmanagement.routing.domain.Route;
import io.github.mohsammarraie.busmanagement.routing.domain.Stop;
import java.util.List;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "app.auth.client-secret=test-only")
@Import(PostgresTestConfiguration.class)
class RoutingDatabaseIntegrationTests {
    @Autowired Flyway flyway;
    @Autowired JdbcTemplate jdbc;

    @Test
    void upgradesAnExistingV1DatabaseWithoutChangingItsBuses() {
        String schema = "routing_upgrade_test";
        var source = flyway.getConfiguration().getDataSource();
        try {
            Flyway.configure().dataSource(source).defaultSchema(schema).schemas(schema)
                    .locations("classpath:db/migration").target("1").load().migrate();
            jdbc.update("INSERT INTO " + schema + ".buses (registration_number, capacity) VALUES ('UPGRADE-DEMO', 40)");
            Flyway upgrade = Flyway.configure().dataSource(source).defaultSchema(schema).schemas(schema)
                    .locations("classpath:db/migration").target("2").load();
            assertThat(upgrade.migrate().migrationsExecuted).isEqualTo(1);
            assertThat(upgrade.validateWithResult().validationSuccessful).isTrue();
            assertThat(upgrade.migrate().migrationsExecuted).isZero();
            assertThat(jdbc.queryForObject("SELECT registration_number FROM " + schema + ".buses", String.class))
                    .isEqualTo("UPGRADE-DEMO");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM " + schema + ".stops", Integer.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM " + schema + ".routes", Integer.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM " + schema + ".flyway_schema_history WHERE success AND version IS NOT NULL", Integer.class))
                    .isEqualTo(2);
            jdbc.update("INSERT INTO " + schema + ".stops (name_en) VALUES ('Upgrade station')");
            jdbc.update("INSERT INTO " + schema + ".routes (code, source_en, destination_en) VALUES ('UPGRADE', 'From', 'To')");
            jdbc.update("INSERT INTO " + schema + ".route_stops SELECT r.id, 0, s.id FROM "
                    + schema + ".routes r CROSS JOIN " + schema + ".stops s");
            Flyway schedulingUpgrade = Flyway.configure().dataSource(source).defaultSchema(schema).schemas(schema)
                    .locations("classpath:db/migration").target("3").load();
            assertThat(schedulingUpgrade.migrate().migrationsExecuted).isEqualTo(1);
            assertThat(schedulingUpgrade.validateWithResult().validationSuccessful).isTrue();
            assertThat(jdbc.queryForObject("SELECT name_en FROM " + schema + ".stops", String.class))
                    .isEqualTo("Upgrade station");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM " + schema + ".route_stops", Integer.class))
                    .isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM " + schema + ".schedules", Integer.class))
                    .isZero();
            jdbc.update("INSERT INTO " + schema + ".schedules (route_id, route_code, active) "
                    + "SELECT id, code, true FROM " + schema + ".routes");
            jdbc.update("INSERT INTO " + schema + ".schedule_assignments (schedule_id, bus_id, service_date, starts_at, ends_at, version) "
                    + "SELECT s.id, b.id, DATE '2027-01-15', TIMESTAMPTZ '2027-01-15 05:00Z', TIMESTAMPTZ '2027-01-15 06:00Z', 2 "
                    + "FROM " + schema + ".schedules s CROSS JOIN " + schema + ".buses b");
            Flyway tripUpgrade = Flyway.configure().dataSource(source).defaultSchema(schema).schemas(schema)
                    .locations("classpath:db/migration").target("4").load();
            assertThat(tripUpgrade.migrate().migrationsExecuted).isEqualTo(1);
            assertThat(tripUpgrade.validateWithResult().validationSuccessful).isTrue();
            assertThat(jdbc.queryForObject("SELECT version FROM " + schema + ".schedule_assignments WHERE driver_id IS NULL",
                    Long.class)).isEqualTo(2);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM " + schema + ".trips", Long.class)).isZero();
            jdbc.update("INSERT INTO " + schema + ".schedule_stops "
                    + "SELECT s.id, 0, p.id, p.name_en, NULL, NULL, 480 FROM " + schema + ".schedules s CROSS JOIN " + schema + ".stops p");
            jdbc.update("INSERT INTO " + schema + ".stops (name_en) VALUES ('Second station')");
            jdbc.update("INSERT INTO " + schema + ".schedule_stops "
                    + "SELECT s.id, 1, p.id, p.name_en, NULL, NULL, 540 FROM " + schema + ".schedules s CROSS JOIN " + schema
                    + ".stops p WHERE p.name_en = 'Second station'");
            jdbc.update("INSERT INTO " + schema + ".drivers (subject, username) VALUES ('upgrade-driver', 'upgrade-driver')");
            jdbc.update("UPDATE " + schema + ".schedule_assignments SET driver_id = (SELECT id FROM " + schema + ".drivers)");
            jdbc.update("INSERT INTO " + schema + ".trips (assignment_id, driver_id, bus_id, registration_number, status, started_at, ended_at) "
                    + "SELECT id, driver_id, bus_id, 'UPGRADE-DEMO', 'COMPLETED', TIMESTAMPTZ '2027-01-15 05:05Z', TIMESTAMPTZ '2027-01-15 06:12Z' FROM "
                    + schema + ".schedule_assignments");
            Flyway berlinUpgrade = Flyway.configure().dataSource(source).defaultSchema(schema).schemas(schema)
                    .locations("classpath:db/migration").target("5").load();
            assertThat(berlinUpgrade.migrate().migrationsExecuted).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT starts_at = TIMESTAMPTZ '2027-01-15 07:00Z' "
                    + "AND ends_at = TIMESTAMPTZ '2027-01-15 08:00Z' AND version = 3 FROM " + schema + ".schedule_assignments",
                    Boolean.class)).isTrue();
            assertThat(jdbc.queryForObject("SELECT started_at = TIMESTAMPTZ '2027-01-15 05:05Z' "
                    + "AND ended_at = TIMESTAMPTZ '2027-01-15 06:12Z' FROM " + schema + ".trips", Boolean.class)).isTrue();
            Flyway trackingUpgrade = Flyway.configure().dataSource(source).defaultSchema(schema).schemas(schema)
                    .locations("classpath:db/migration").load();
            assertThat(trackingUpgrade.migrate().migrationsExecuted).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM " + schema + ".trip_locations", Long.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT status FROM " + schema + ".trips", String.class)).isEqualTo("COMPLETED");
        } finally {
            // Only the isolated schema in this disposable Testcontainers database is removed.
            jdbc.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
        }
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", " Padded", "Padded ", "Bad\nname"})
    @Transactional
    void databaseRejectsInvalidEnglishNamesWithoutJavaValidation(String name) {
        assertThatThrownBy(() -> jdbc.update("INSERT INTO bus_management.stops (name_en) VALUES (?)", name))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @Transactional
    void databaseAcceptsUntranslatedNamesButRejectsBlankTranslations() {
        long id = insertStop("English only");
        assertThat(jdbc.queryForObject("SELECT name_ar FROM bus_management.stops WHERE id = ?", String.class, id)).isNull();
        assertThatThrownBy(() -> jdbc.update("UPDATE bus_management.stops SET name_de = '' WHERE id = ?", id))
                .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("ck_stops_name_de");
    }

    @ParameterizedTest
    @ValueSource(strings = {"lower", "PAD DED", "", "BAD_", "-PREFIX"})
    @Transactional
    void databaseRejectsInvalidRouteCodes(String code) {
        assertThatThrownBy(() -> insertRoute(code)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @Transactional
    void databaseEnforcesRouteCodeUniqueness() {
        insertRoute("UNIQUE");
        assertThatThrownBy(() -> insertRoute("UNIQUE"))
                .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("uq_routes_code");
    }

    @Test
    @Transactional
    void databasePreventsDuplicateStopsInARouteAtCommit() {
        long stop = insertStop("One");
        long route = insertRoute("DUP-STOPS");
        jdbc.update("INSERT INTO bus_management.route_stops VALUES (?, 0, ?), (?, 1, ?)", route, stop, route, stop);
        assertThatThrownBy(() -> jdbc.execute("SET CONSTRAINTS bus_management.uq_route_stops_stop IMMEDIATE"))
                .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("uq_route_stops_stop");
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 100})
    @Transactional
    void databaseBoundsOrderingPositions(int position) {
        long stop = insertStop("Bounded");
        long route = insertRoute("POSITION");
        assertThatThrownBy(() -> jdbc.update("INSERT INTO bus_management.route_stops VALUES (?, ?, ?)", route, position, stop))
                .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("ck_route_stops_position");
    }

    @Test
    @Transactional
    void databaseRejectsMissingStopReferences() {
        long route = insertRoute("FK-STOP");
        assertThatThrownBy(() -> jdbc.update("INSERT INTO bus_management.route_stops VALUES (?, 0, ?)", route, Long.MAX_VALUE))
                .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("fk_route_stops_stop");
    }

    @Test
    @Transactional
    void databaseRejectsMissingRouteReferences() {
        long stop = insertStop("FK-Route");
        assertThatThrownBy(() -> jdbc.update("INSERT INTO bus_management.route_stops VALUES (?, 0, ?)", Long.MAX_VALUE, stop))
                .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("fk_route_stops_route");
    }

    @Test
    void domainObjectsAlsoRejectInvalidNamesAndRepeatedStops() {
        var name = new LocalizedText("Valid", null, null);
        assertThatThrownBy(() -> new Stop(new LocalizedText(" Bad", null, null), true)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Route("A1", name, name, true, List.of(1L, 1L))).isInstanceOf(IllegalArgumentException.class);
        Route route = new Route("A1", name, name, true, List.of(1L));
        assertThatThrownBy(() -> route.getStopIds().add(2L)).isInstanceOf(UnsupportedOperationException.class);
    }

    private long insertStop(String name) {
        return jdbc.queryForObject("INSERT INTO bus_management.stops (name_en) VALUES (?) RETURNING id", Long.class, name);
    }

    private long insertRoute(String code) {
        return jdbc.queryForObject("INSERT INTO bus_management.routes (code, source_en, destination_en) VALUES (?, 'From', 'To') RETURNING id", Long.class, code);
    }
}
