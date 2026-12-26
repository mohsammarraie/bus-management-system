package io.github.mohsammarraie.busmanagement.trips.api;

import io.github.mohsammarraie.busmanagement.scheduling.api.ScheduleModels.Assignment;
import io.github.mohsammarraie.busmanagement.scheduling.api.ScheduleModels.Page;
import io.github.mohsammarraie.busmanagement.trips.api.TripModels.*;
import io.github.mohsammarraie.busmanagement.trips.application.TripService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "Trip lifecycle", description = "Dated bookings and trips scoped to the signed-in DRIVER.")
public class TripController {
    private final TripService service;

    public TripController(TripService service) {
        this.service = service;
    }

    @GetMapping("/drivers")
    @Operation(summary = "List registered drivers (ADMIN)")
    public Page<Driver> drivers(@RequestParam(defaultValue = "0") @Min(0) @Max(10000) int page,
                                @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return service.drivers(page, size);
    }

    @PutMapping("/driver/profile")
    @Operation(summary = "Register or update the signed-in driver's assignment profile")
    public Driver registerDriver() {
        return service.registerDriver();
    }

    @GetMapping("/driver/assignments")
    @Operation(summary = "List your dated bookings, optionally filtered by service date")
    public Page<Assignment> assignments(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate serviceDate,
            @RequestParam(defaultValue = "0") @Min(0) @Max(10000) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return service.assignments(serviceDate, page, size);
    }

    @GetMapping("/driver/assignments/{id}")
    @Operation(summary = "Read your booking, earliest start and ordered timetable stops")
    public DriverAssignment assignment(@PathVariable @Positive long id) {
        return service.assignment(id);
    }

    @PostMapping("/driver/assignments/{id}/trips")
    @Operation(summary = "Start a trip within the booking's start window, or return the existing trip")
    public Trip start(@PathVariable @Positive long id) {
        return service.start(id);
    }

    @GetMapping("/driver/trips")
    @Operation(summary = "List your trips, optionally filtered by status")
    public Page<Trip> trips(@RequestParam(required = false) TripStatus status,
                            @RequestParam(defaultValue = "0") @Min(0) @Max(10000) int page,
                            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return service.trips(status, page, size);
    }

    @GetMapping("/driver/trips/{id}")
    @Operation(summary = "Read your trip")
    public Trip trip(@PathVariable @Positive long id) {
        return service.trip(id);
    }

    @PostMapping("/driver/trips/{id}/complete")
    @Operation(summary = "Complete your active trip")
    public Trip complete(@PathVariable @Positive long id) {
        return service.complete(id);
    }

    @PostMapping("/driver/trips/{id}/cancel")
    @Operation(summary = "Cancel your active trip")
    public Trip cancel(@PathVariable @Positive long id) {
        return service.cancel(id);
    }
}
