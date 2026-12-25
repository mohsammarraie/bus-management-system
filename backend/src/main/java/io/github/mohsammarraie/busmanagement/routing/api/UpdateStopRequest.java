package io.github.mohsammarraie.busmanagement.routing.api;

import io.github.mohsammarraie.busmanagement.routing.domain.LocalizedText;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

@Schema(additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
public record UpdateStopRequest(
        @NotNull(message = "REQUIRED") @Valid LocalizedText name,
        @NotNull(message = "REQUIRED") Boolean active,
        @Schema(description = "Version from the latest read")
        @NotNull(message = "REQUIRED") @PositiveOrZero(message = "NON_NEGATIVE") Long version) {
}
