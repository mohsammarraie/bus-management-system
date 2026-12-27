package io.github.mohsammarraie.busmanagement.tracking.api;

import io.github.mohsammarraie.busmanagement.scheduling.api.ScheduleModels.Page;
import io.github.mohsammarraie.busmanagement.tracking.api.TrackingModels.*;
import io.github.mohsammarraie.busmanagement.tracking.application.TrackingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "Live tracking", description = "Driver position publishing and passenger viewing.")
public class TrackingController {
    private final TrackingService tracking;

    public TrackingController(TrackingService tracking) {
        this.tracking = tracking;
    }

    @PostMapping("/driver/trips/{id}/locations")
    @Operation(summary = "Publish a position for your active trip")
    public ResponseEntity<Position> publish(@PathVariable @Positive long id,
                                             @RequestBody @Valid SubmitLocation body) {
        return noStore(tracking.publish(id, body));
    }

    @GetMapping("/passenger/trips")
    @Operation(summary = "List active trips")
    public ResponseEntity<Page<ActiveTrip>> activeTrips(
            @RequestParam(defaultValue = "0") @Min(0) @Max(10000) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return noStore(tracking.activeTrips(page, size));
    }

    @GetMapping("/passenger/trips/{id}/locations/latest")
    @Operation(summary = "Read the latest position and current trip status")
    public ResponseEntity<TripLocation> latest(@PathVariable @Positive long id) {
        return noStore(tracking.latest(id));
    }

    private static <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}
