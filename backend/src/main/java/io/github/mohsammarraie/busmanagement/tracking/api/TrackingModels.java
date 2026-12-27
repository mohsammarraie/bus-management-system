package io.github.mohsammarraie.busmanagement.tracking.api;

import io.github.mohsammarraie.busmanagement.routing.domain.LocalizedText;
import io.github.mohsammarraie.busmanagement.trips.api.TripModels.TripStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;

public final class TrackingModels {
    private TrackingModels() {}

    @Schema(additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
    public record SubmitLocation(
            @NotNull(message = "REQUIRED") @DecimalMin(value = "-90", message = "OUT_OF_RANGE")
            @DecimalMax(value = "90", message = "OUT_OF_RANGE") Double latitude,
            @NotNull(message = "REQUIRED") @DecimalMin(value = "-180", message = "OUT_OF_RANGE")
            @DecimalMax(value = "180", message = "OUT_OF_RANGE") Double longitude,
            @NotNull(message = "REQUIRED") @DecimalMin(value = "0", message = "OUT_OF_RANGE")
            @DecimalMax(value = "10000", message = "OUT_OF_RANGE") Double accuracyMeters,
            @NotNull(message = "REQUIRED") Instant capturedAt) {}

    public record Position(double latitude, double longitude, double accuracyMeters, Instant capturedAt,
                           Instant receivedAt) {}

    public record ActiveTrip(long id, String routeCode, String registrationNumber, LocalizedText destination,
                             Instant plannedStart, Instant plannedEnd, Instant lastCapturedAt) {}

    public enum LocationState { AWAITING_POSITION, FRESH, STALE, TRIP_ENDED }

    public record TripLocation(long tripId, TripStatus tripStatus, LocationState locationState, Position position) {}
}
