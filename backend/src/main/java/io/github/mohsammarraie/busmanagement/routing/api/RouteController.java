package io.github.mohsammarraie.busmanagement.routing.api;

import io.github.mohsammarraie.busmanagement.routing.application.RouteService;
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
@RequestMapping("/api/v1/routes")
@Tag(name = "Routes", description = "ADMIN-only routes with atomic, versioned stop ordering.")
public class RouteController {
    private final RouteService routes;

    public RouteController(RouteService routes) { this.routes = routes; }

    @GetMapping
    @Operation(operationId = "listRoutes", summary = "List routes; search code/source/destination in all three languages",
            description = "q is a case-insensitive literal substring. Sorting adds an ID tie-breaker.")
    public RoutingPage<RouteResponse> list(
            @RequestParam(defaultValue = "0") @Min(0) @Max(10000) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            @RequestParam(defaultValue = "code") @Pattern(regexp = "id|code|active") String sort,
            @RequestParam(defaultValue = "asc") @Pattern(regexp = "asc|desc") String direction,
            @RequestParam(required = false, name = "q") @Size(max = 100) String query,
            @RequestParam(required = false) Boolean active) {
        return routes.list(page, size, sort, direction, query, active);
    }

    @GetMapping("/{id}")
    @Operation(operationId = "getRoute", summary = "Read route details, ordered stop IDs and version")
    public RouteResponse get(@PathVariable @Positive long id) { return routes.get(id); }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(operationId = "createRoute", summary = "Create a route and its ordered stop references")
    public ResponseEntity<RouteResponse> create(@Valid @RequestBody CreateRouteRequest request) {
        RouteResponse route = routes.create(request.code(), request.source(), request.destination(),
                request.active(), request.stopIds());
        return ResponseEntity.created(URI.create("/api/v1/routes/" + route.id())).body(route);
    }

    @PutMapping("/{id}")
    @Operation(operationId = "updateRoute", summary = "Replace route details and complete stop ordering atomically",
            description = "Send all editable fields and the latest route version. A stop-order-only change also increments the route version.")
    public RouteResponse update(@PathVariable @Positive long id, @Valid @RequestBody UpdateRouteRequest request) {
        return routes.update(id, request.code(), request.source(), request.destination(),
                request.active(), request.stopIds(), request.version());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(operationId = "deleteRoute", summary = "Delete an unreferenced route and its ordering",
            description = "Requires the latest route version. Reusable stops are retained; future schedule references prevent deletion.")
    public ResponseEntity<Void> delete(@PathVariable @Positive long id, @RequestParam @PositiveOrZero long version) {
        routes.delete(id, version);
        return ResponseEntity.noContent().build();
    }
}
