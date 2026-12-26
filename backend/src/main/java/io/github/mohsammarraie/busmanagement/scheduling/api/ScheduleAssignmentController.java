package io.github.mohsammarraie.busmanagement.scheduling.api;

import io.github.mohsammarraie.busmanagement.scheduling.api.ScheduleModels.*;
import io.github.mohsammarraie.busmanagement.scheduling.application.SchedulingService;
import io.github.mohsammarraie.busmanagement.trips.api.TripModels.AssignDriver;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.net.URI;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/schedule-assignments")
@Tag(name = "Schedule assignments", description = "ADMIN management and overview of dated bus bookings.")
public class ScheduleAssignmentController {
    private final SchedulingService service;

    public ScheduleAssignmentController(SchedulingService service) {
        this.service = service;
    }

    @GetMapping
    @Operation(summary = "List assignments, optionally filtered by service date and bus")
    public Page<Assignment> list(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate serviceDate,
            @RequestParam(required = false) @Positive Long busId,
            @RequestParam(defaultValue = "0") @Min(0) @Max(10000) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return service.assignments(serviceDate, busId, page, size);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Read an assignment and its reserved time window")
    public Assignment get(@PathVariable @Positive long id) {
        return service.assignment(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Reserve an available bus for one timetable and service date")
    public ResponseEntity<Assignment> create(@Valid @RequestBody CreateAssignment body) {
        var assignment = service.createAssignment(body);
        return ResponseEntity.created(URI.create("/api/v1/schedule-assignments/" + assignment.id())).body(assignment);
    }

    @PutMapping("/{id}")
    @Operation(summary = "Reassign the bus or service date using the latest version")
    public Assignment update(@PathVariable @Positive long id, @Valid @RequestBody UpdateAssignment body) {
        return service.updateAssignment(id, body);
    }

    @PutMapping("/{id}/driver")
    @Operation(summary = "Assign a registered driver or unassign using the latest version")
    public Assignment assignDriver(@PathVariable @Positive long id, @Valid @RequestBody AssignDriver body) {
        return service.assignDriver(id, body);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Release an assignment using its latest version")
    public void delete(@PathVariable @Positive long id, @RequestParam @PositiveOrZero long version) {
        service.deleteAssignment(id, version);
    }
}
