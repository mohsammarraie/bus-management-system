package io.github.mohsammarraie.busmanagement.routing.api;

import io.github.mohsammarraie.busmanagement.routing.domain.LocalizedText;
import io.github.mohsammarraie.busmanagement.routing.domain.Route;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.util.List;

@Schema(additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
public record CreateRouteRequest(
        @Schema(example = "R1") @NotBlank(message = "REQUIRED")
        @Size(max = 32, message = "TOO_LONG") @Pattern(regexp = Route.CODE_PATTERN, message = "FORMAT") String code,
        @NotNull(message = "REQUIRED") @Valid LocalizedText source,
        @NotNull(message = "REQUIRED") @Valid LocalizedText destination,
        @NotNull(message = "REQUIRED") Boolean active,
        @Schema(description = "Ordered, distinct existing stop IDs; 0–100 entries. Empty routes can be prepared before adding stops.")
        @NotNull(message = "REQUIRED") @Size(max = Route.MAX_STOPS, message = "TOO_MANY")
        List<@NotNull(message = "REQUIRED") @Positive(message = "POSITIVE") Long> stopIds) {
}
