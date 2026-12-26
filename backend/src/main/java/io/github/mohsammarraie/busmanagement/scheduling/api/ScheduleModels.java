package io.github.mohsammarraie.busmanagement.scheduling.api;

import io.github.mohsammarraie.busmanagement.routing.domain.LocalizedText;
import io.github.mohsammarraie.busmanagement.trips.api.TripModels.TripStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public final class ScheduleModels {
    private ScheduleModels() {}

    @Schema(additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
    public record StopTime(
            @NotNull(message = "REQUIRED") @Positive(message = "POSITIVE") Long stopId,
            @Schema(example = "23:45") @NotNull(message = "REQUIRED")
            @Pattern(regexp = "(?:[01][0-9]|2[0-3]):[0-5][0-9]", message = "FORMAT") String time,
            @NotNull(message = "REQUIRED") @Min(value = 0, message = "OUT_OF_RANGE")
            @Max(value = 1, message = "OUT_OF_RANGE") Integer dayOffset) {}

    @Schema(additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
    public record CreateSchedule(
            @NotNull(message = "REQUIRED") @Positive(message = "POSITIVE") Long routeId,
            @NotNull(message = "REQUIRED") Boolean active,
            @NotNull(message = "REQUIRED") @Size(min = 2, max = 100, message = "OUT_OF_RANGE")
            List<@NotNull(message = "REQUIRED") @Valid StopTime> stopTimes) {}

    @Schema(additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
    public record UpdateSchedule(
            @NotNull(message = "REQUIRED") Boolean active,
            @NotNull(message = "REQUIRED") @Size(min = 2, max = 100, message = "OUT_OF_RANGE")
            List<@NotNull(message = "REQUIRED") @Valid StopTime> stopTimes,
            @NotNull(message = "REQUIRED") @PositiveOrZero(message = "NON_NEGATIVE") Long version) {}

    @Schema(additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
    public record CreateAssignment(
            @NotNull(message = "REQUIRED") @Positive(message = "POSITIVE") Long scheduleId,
            @NotNull(message = "REQUIRED") @Positive(message = "POSITIVE") Long busId,
            @NotNull(message = "REQUIRED") LocalDate serviceDate) {}

    @Schema(additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
    public record UpdateAssignment(
            @NotNull(message = "REQUIRED") @Positive(message = "POSITIVE") Long busId,
            @NotNull(message = "REQUIRED") LocalDate serviceDate,
            @NotNull(message = "REQUIRED") @PositiveOrZero(message = "NON_NEGATIVE") Long version) {}

    public record ScheduledStop(long stopId, LocalizedText name, String time, int dayOffset) {}

    public record Schedule(long id, long routeId, String routeCode, boolean active, long version,
                           String timeZone, List<ScheduledStop> stopTimes) {}

    public record Assignment(long id, long scheduleId, long routeId, String routeCode, long busId,
                             String registrationNumber, LocalDate serviceDate, Instant startsAt,
                             Instant endsAt, String timeZone, long version, Long driverId, String driverUsername,
                             Long tripId, TripStatus tripStatus) {}

    public record Page<T>(List<T> content, int page, int size, long totalElements, long totalPages) {
        public static <T> Page<T> of(List<T> content, int page, int size, long total) {
            return new Page<>(content, page, size, total, (total + size - 1) / size);
        }
    }
}
