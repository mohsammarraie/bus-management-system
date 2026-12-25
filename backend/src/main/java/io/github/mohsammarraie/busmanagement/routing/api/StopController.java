package io.github.mohsammarraie.busmanagement.routing.api;

import io.github.mohsammarraie.busmanagement.routing.application.StopService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/stops")
@Tag(name = "Stops", description = "ADMIN-only reusable stop management; referenced stops cannot be deleted.")
public class StopController {
    private final StopService stops;

    public StopController(StopService stops) { this.stops = stops; }

    @GetMapping
    @Operation(operationId = "listStops", summary = "List stops; search names in all three languages",
            description = "q is a case-insensitive literal substring. Name sorting uses English, with an ID tie-breaker.")
    public RoutingPage<StopResponse> list(
            @RequestParam(defaultValue = "0") @Min(0) @Max(10000) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            @RequestParam(defaultValue = "name") @Pattern(regexp = "id|name|active") String sort,
            @RequestParam(defaultValue = "asc") @Pattern(regexp = "asc|desc") String direction,
            @RequestParam(required = false, name = "q") @Size(max = 100) String query,
            @RequestParam(required = false) Boolean active) {
        return stops.list(page, size, sort, direction, query, active);
    }

    @GetMapping("/{id}")
    @Operation(operationId = "getStop", summary = "Read a stop and its version")
    public StopResponse get(@PathVariable @Positive long id) { return stops.get(id); }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(operationId = "createStop", summary = "Create a reusable stop")
    public ResponseEntity<StopResponse> create(@Valid @RequestBody CreateStopRequest request) {
        StopResponse stop = stops.create(request.name(), request.active());
        return ResponseEntity.created(URI.create("/api/v1/stops/" + stop.id())).body(stop);
    }

    @PutMapping("/{id}")
    @Operation(operationId = "updateStop", summary = "Replace stop names/status using its latest version")
    public StopResponse update(@PathVariable @Positive long id, @Valid @RequestBody UpdateStopRequest request) {
        return stops.update(id, request.name(), request.active(), request.version());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(operationId = "deleteStop", summary = "Delete an unreferenced stop",
            description = "Requires the latest version. Deactivate referenced stops with PUT instead.")
    public ResponseEntity<Void> delete(@PathVariable @Positive long id, @RequestParam @PositiveOrZero long version) {
        stops.delete(id, version);
        return ResponseEntity.noContent().build();
    }
}
