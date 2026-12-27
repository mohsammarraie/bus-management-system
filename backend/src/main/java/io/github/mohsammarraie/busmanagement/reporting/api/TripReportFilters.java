package io.github.mohsammarraie.busmanagement.reporting.api;

import io.github.mohsammarraie.busmanagement.trips.api.TripModels.TripStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Positive;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;

public record TripReportFilters(
        @Schema(description = "First Berlin service date, inclusive")
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @Schema(description = "Last Berlin service date, inclusive")
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
        @Positive(message = "POSITIVE") Long routeId,
        @Positive(message = "POSITIVE") Long busId,
        @Positive(message = "POSITIVE") Long driverId,
        TripStatus status) {

    @AssertTrue(message = "INVALID_DATE_RANGE")
    @Schema(hidden = true)
    public boolean isDateRangeValid() {
        return validDate(from) && validDate(to) && (from == null || to == null || !from.isAfter(to));
    }

    private static boolean validDate(LocalDate date) {
        return date == null || date.getYear() >= 2000 && date.getYear() <= 9999;
    }
}
