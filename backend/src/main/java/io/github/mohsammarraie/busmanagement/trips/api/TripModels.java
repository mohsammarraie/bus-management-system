package io.github.mohsammarraie.busmanagement.trips.api;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import io.github.mohsammarraie.busmanagement.scheduling.api.ScheduleModels.Assignment;
import io.github.mohsammarraie.busmanagement.scheduling.api.ScheduleModels.ScheduledStop;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public final class TripModels {
    private TripModels() {}

    public enum TripStatus { IN_PROGRESS, COMPLETED, CANCELLED }

    public enum AssignmentStatus { IN_PROGRESS, READY_TO_START, UPCOMING, COMPLETED, MISSED, CANCELLED }

    public record DriverAssignmentRow(@JsonUnwrapped Assignment assignment, AssignmentStatus assignmentStatus) {}

    public record Driver(long id, String username) {}

    @Schema(additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
    public record AssignDriver(
            @JsonProperty(required = true)
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED, nullable = true, description = "Use null to unassign.")
            @Positive(message = "POSITIVE") Long driverId,
            @NotNull(message = "REQUIRED") @PositiveOrZero(message = "NON_NEGATIVE") Long version) {}

    public record DriverAssignment(Assignment assignment, Instant earliestStart, List<ScheduledStop> stopTimes) {}

    public record Trip(long id, long assignmentId, long scheduleId, long routeId, String routeCode, long busId,
                       String registrationNumber, LocalDate serviceDate, Instant plannedStart, Instant plannedEnd,
                       TripStatus status, Instant startedAt, Instant endedAt) {}
}
