package io.github.mohsammarraie.busmanagement.trips.application;

import io.github.mohsammarraie.busmanagement.scheduling.api.ScheduleModels.Assignment;
import io.github.mohsammarraie.busmanagement.scheduling.api.ScheduleModels.Page;
import io.github.mohsammarraie.busmanagement.scheduling.application.SchedulingException;
import io.github.mohsammarraie.busmanagement.scheduling.persistence.SchedulingRepository;
import io.github.mohsammarraie.busmanagement.trips.api.TripModels.*;
import io.github.mohsammarraie.busmanagement.trips.persistence.TripRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import static io.github.mohsammarraie.busmanagement.scheduling.application.SchedulingException.Reason.*;

@Service
@PreAuthorize("hasRole('DRIVER')")
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class TripService {
    private static final Duration EARLY_START = Duration.ofMinutes(30);

    private final TripRepository trips;
    private final SchedulingRepository scheduling;
    private final Clock clock;

    public TripService(TripRepository trips, SchedulingRepository scheduling, Clock clock) {
        this.trips = trips;
        this.scheduling = scheduling;
        this.clock = clock;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Driver registerDriver() {
        var user = (OidcUser) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        return trips.registerDriver(user.getSubject(), user.getPreferredUsername());
    }

    @PreAuthorize("hasRole('ADMIN')")
    public Page<Driver> drivers(int page, int size) {
        return trips.drivers(page, size);
    }

    public Page<DriverAssignmentRow> assignments(LocalDate date, int page, int size) {
        if (date != null && (date.getYear() < 2000 || date.getYear() > 9999)) {
            throw new SchedulingException(SERVICE_DATE_INVALID);
        }
        Instant now = now();
        return currentDriver().map(driver ->
                        scheduling.driverAssignments(date, driver.id(), now, now.plus(EARLY_START), page, size))
                .orElseGet(() -> Page.of(List.of(), page, size, 0));
    }

    public DriverAssignment assignment(long id) {
        var assignment = ownedAssignment(id, currentDriver().orElseThrow(() -> new SchedulingException(ASSIGNMENT_NOT_FOUND)));
        var schedule = scheduling.schedule(assignment.scheduleId(), false)
                .orElseThrow(() -> new SchedulingException(SCHEDULE_NOT_FOUND));
        return new DriverAssignment(assignment, earliestStart(assignment), schedule.stopTimes());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Trip start(long assignmentId) {
        var driver = currentDriver().orElseThrow(() -> new SchedulingException(ASSIGNMENT_NOT_FOUND));
        var initial = ownedAssignment(assignmentId, driver);
        // Take the same schedule lock as booking mutations, then recheck ownership and trip state.
        var schedule = scheduling.schedule(initial.scheduleId(), true)
                .orElseThrow(() -> new SchedulingException(ASSIGNMENT_NOT_FOUND));
        var assignment = ownedAssignment(assignmentId, driver);
        if (assignment.tripId() != null) return requireTrip(assignment.tripId(), driver.id());

        if (!schedule.active()) throw new SchedulingException(SCHEDULE_INACTIVE);
        var route = scheduling.lockRoute(schedule.routeId()).orElseThrow(() -> new SchedulingException(ROUTE_NOT_FOUND));
        if (!route.active()) throw new SchedulingException(ROUTE_INACTIVE);
        var bus = scheduling.lockBuses(List.of(assignment.busId())).getFirst();
        if (!bus.active()) throw new SchedulingException(BUS_INACTIVE);
        Instant now = now();
        if (now.isBefore(earliestStart(assignment)) || !now.isBefore(assignment.endsAt())) {
            throw new SchedulingException(TRIP_OUTSIDE_START_WINDOW);
        }
        long id = trips.start(assignmentId, driver.id(), bus.id(), now)
                .orElseThrow(() -> new SchedulingException(ACTIVE_TRIP_CONFLICT));
        return requireTrip(id, driver.id());
    }

    public Page<Trip> trips(TripStatus status, int page, int size) {
        return currentDriver().map(driver -> trips.trips(driver.id(), status, page, size))
                .orElseGet(() -> Page.of(List.of(), page, size, 0));
    }

    public Trip trip(long id) {
        return requireTrip(id, tripDriver().id());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Trip complete(long id) {
        return finish(id, TripStatus.COMPLETED);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Trip cancel(long id) {
        return finish(id, TripStatus.CANCELLED);
    }

    private Trip finish(long id, TripStatus status) {
        long driverId = tripDriver().id();
        trips.finish(id, driverId, status, now());
        var trip = requireTrip(id, driverId);
        if (trip.status() != status) throw new SchedulingException(TRIP_STATE_CONFLICT);
        return trip;
    }

    private Optional<Driver> currentDriver() {
        return trips.driverBySubject(SecurityContextHolder.getContext().getAuthentication().getName());
    }

    private Driver tripDriver() {
        return currentDriver().orElseThrow(() -> new SchedulingException(TRIP_NOT_FOUND));
    }

    private Assignment ownedAssignment(long id, Driver driver) {
        return scheduling.assignment(id).filter(row -> Objects.equals(row.driverId(), driver.id()))
                .orElseThrow(() -> new SchedulingException(ASSIGNMENT_NOT_FOUND));
    }

    private Trip requireTrip(long id, long driverId) {
        return trips.trip(id, driverId).orElseThrow(() -> new SchedulingException(TRIP_NOT_FOUND));
    }

    private static Instant earliestStart(Assignment assignment) {
        return assignment.startsAt().minus(EARLY_START);
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }
}
