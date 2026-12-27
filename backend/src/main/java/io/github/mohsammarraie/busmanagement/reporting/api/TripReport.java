package io.github.mohsammarraie.busmanagement.reporting.api;

import io.github.mohsammarraie.busmanagement.trips.api.TripModels.TripStatus;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;

public record TripReport(long id, LocalDate serviceDate, long routeId, String routeCode, long busId,
                         String registrationNumber, long driverId, String driverUsername, TripStatus status,
                         Instant plannedStart, Instant plannedEnd, Instant startedAt, Instant endedAt,
                         Punctuality punctuality) {
    public enum Punctuality {
        EARLY, ON_TIME, LATE;

        private static final Duration TOLERANCE = Duration.ofMinutes(10);

        public static Punctuality of(Instant plannedStart, Instant startedAt) {
            Duration difference = Duration.between(plannedStart, startedAt);
            if (difference.compareTo(TOLERANCE.negated()) < 0) return EARLY;
            if (difference.compareTo(TOLERANCE) > 0) return LATE;
            return ON_TIME;
        }
    }
}
