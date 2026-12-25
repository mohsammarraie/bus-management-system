package io.github.mohsammarraie.busmanagement.routing.api;

import io.github.mohsammarraie.busmanagement.routing.domain.LocalizedText;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

@Schema(additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
public record CreateStopRequest(
        @NotNull(message = "REQUIRED") @Valid LocalizedText name,
        @NotNull(message = "REQUIRED") Boolean active) {
}
