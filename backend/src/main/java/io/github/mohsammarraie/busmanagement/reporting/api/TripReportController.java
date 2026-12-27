package io.github.mohsammarraie.busmanagement.reporting.api;

import io.github.mohsammarraie.busmanagement.reporting.application.TripReportService;
import io.github.mohsammarraie.busmanagement.scheduling.api.ScheduleModels.Page;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/reports/trips")
@Tag(name = "Trip reports", description = "Admin reporting on trip executions.")
public class TripReportController {
    private final TripReportService reporting;

    public TripReportController(TripReportService reporting) {
        this.reporting = reporting;
    }

    @GetMapping
    @Operation(summary = "List trip executions by service date, route, bus, driver or status")
    public ResponseEntity<Page<TripReport>> listTrips(
            @Valid @ParameterObject @ModelAttribute TripReportFilters filters,
            @RequestParam(defaultValue = "0") @Min(0) @Max(10000) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(reporting.list(filters, page, size));
    }
}
