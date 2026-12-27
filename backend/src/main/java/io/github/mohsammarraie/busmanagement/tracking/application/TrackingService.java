package io.github.mohsammarraie.busmanagement.tracking.application;

import io.github.mohsammarraie.busmanagement.scheduling.api.ScheduleModels.Page;
import io.github.mohsammarraie.busmanagement.scheduling.application.SchedulingException;
import io.github.mohsammarraie.busmanagement.tracking.api.TrackingModels.*;
import io.github.mohsammarraie.busmanagement.tracking.persistence.TrackingRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import static io.github.mohsammarraie.busmanagement.scheduling.application.SchedulingException.Reason.TRIP_NOT_FOUND;
import static io.github.mohsammarraie.busmanagement.tracking.application.TrackingException.Reason.*;
import static io.github.mohsammarraie.busmanagement.trips.api.TripModels.TripStatus.IN_PROGRESS;

@Service
public class TrackingService {
    public static final int PUBLISH_INTERVAL_SECONDS = 5;
    private static final Duration MAX_AGE = Duration.ofSeconds(30);
    private static final Duration FUTURE_TOLERANCE = Duration.ofSeconds(5);

    private final TrackingRepository repository;
    private final Clock clock;

    public TrackingService(TrackingRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    @PreAuthorize("hasRole('DRIVER')")
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Position publish(long tripId, SubmitLocation input) {
        var user = (OidcUser) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        var trip = repository.lockOwnedTrip(tripId, user.getSubject())
                .orElseThrow(() -> new SchedulingException(TRIP_NOT_FOUND));
        if (trip.status() != IN_PROGRESS) throw new TrackingException(LOCATION_TRIP_ENDED);

        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        Instant captured = input.capturedAt().truncatedTo(ChronoUnit.MICROS);
        var previous = repository.position(tripId).orElse(null);
        if (previous != null && captured.equals(previous.capturedAt())) {
            if (input.latitude() == previous.latitude() && input.longitude() == previous.longitude()
                    && input.accuracyMeters() == previous.accuracyMeters()) return previous;
            throw new TrackingException(LOCATION_SAMPLE_CONFLICT);
        }
        if (captured.isBefore(now.minus(MAX_AGE)) || captured.isBefore(trip.startedAt().minus(MAX_AGE))
                || captured.isAfter(now.plus(FUTURE_TOLERANCE))) {
            throw new TrackingException(LOCATION_TIMESTAMP_INVALID);
        }
        if (previous != null) {
            if (captured.isBefore(previous.capturedAt())) throw new TrackingException(LOCATION_OUT_OF_ORDER);
            if (now.isBefore(previous.receivedAt().plusSeconds(PUBLISH_INTERVAL_SECONDS))) {
                throw new TrackingException(LOCATION_RATE_LIMITED);
            }
        }
        var position = new Position(input.latitude(), input.longitude(), input.accuracyMeters(), captured, now);
        repository.save(tripId, position);
        return position;
    }

    @PreAuthorize("hasRole('PASSENGER')")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Page<ActiveTrip> activeTrips(int page, int size) {
        return repository.activeTrips(page, size);
    }

    @PreAuthorize("hasRole('PASSENGER')")
    public TripLocation latest(long tripId) {
        var snapshot = repository.snapshot(tripId).orElseThrow(() -> new SchedulingException(TRIP_NOT_FOUND));
        var position = snapshot.position();
        LocationState state;
        if (snapshot.status() != IN_PROGRESS) state = LocationState.TRIP_ENDED;
        else if (position == null) state = LocationState.AWAITING_POSITION;
        else if (!position.capturedAt().plus(MAX_AGE).isAfter(clock.instant())) state = LocationState.STALE;
        else state = LocationState.FRESH;
        return new TripLocation(tripId, snapshot.status(), state, position);
    }
}
