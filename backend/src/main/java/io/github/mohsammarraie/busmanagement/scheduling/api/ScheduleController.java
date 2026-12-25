package io.github.mohsammarraie.busmanagement.scheduling.api;

import io.github.mohsammarraie.busmanagement.scheduling.api.ScheduleModels.*;
import io.github.mohsammarraie.busmanagement.scheduling.application.SchedulingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/schedules")
@Tag(name = "Schedules", description = "ADMIN management of reusable timetables.")
public class ScheduleController {
    private final SchedulingService service;

    public ScheduleController(SchedulingService service) {
        this.service = service;
    }

    @GetMapping
    @Operation(summary = "List timetables, optionally filtered by route")
    public Page<Schedule> list(@RequestParam(required = false) @Positive Long routeId,
            @RequestParam(defaultValue = "0") @Min(0) @Max(10000) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return service.schedules(routeId, page, size);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Read a timetable and its ordered stop times")
    public Schedule get(@PathVariable @Positive long id) {
        return service.schedule(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Create a timetable using the route's current stop order")
    public ResponseEntity<Schedule> create(@Valid @RequestBody CreateSchedule body) {
        var schedule = service.createSchedule(body);
        return ResponseEntity.created(URI.create("/api/v1/schedules/" + schedule.id())).body(schedule);
    }

    @PutMapping("/{id}")
    @Operation(summary = "Update an unassigned timetable's times or change its active status")
    public Schedule update(@PathVariable @Positive long id, @Valid @RequestBody UpdateSchedule body) {
        return service.updateSchedule(id, body);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Delete an unassigned timetable using its latest version")
    public void delete(@PathVariable @Positive long id, @RequestParam @PositiveOrZero long version) {
        service.deleteSchedule(id, version);
    }
}
