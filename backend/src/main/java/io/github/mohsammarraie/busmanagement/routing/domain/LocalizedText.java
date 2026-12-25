package io.github.mohsammarraie.busmanagement.routing.domain;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.persistence.Embeddable;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

@Embeddable
@Schema(additionalProperties = Schema.AdditionalPropertiesValue.FALSE,
        description = "English is required. German/Arabic are optional; null means untranslated, with English fallback. No surrounding Unicode whitespace or control characters.")
public record LocalizedText(
        @NotBlank(message = "REQUIRED") @Size(max = MAX_LENGTH, message = "TOO_LONG")
        @Pattern(regexp = PATTERN, message = "FORMAT") String en,
        @Schema(nullable = true) @Size(max = MAX_LENGTH, message = "TOO_LONG") @Pattern(regexp = PATTERN, message = "FORMAT") String de,
        @Schema(nullable = true) @Size(max = MAX_LENGTH, message = "TOO_LONG") @Pattern(regexp = PATTERN, message = "FORMAT") String ar) {
    public static final int MAX_LENGTH = 512;
    public static final String PATTERN = "(?U)[^\\s\\p{Cc}](?:[^\\p{Cc}]*[^\\s\\p{Cc}])?";

    public void requireValid() {
        if (en == null || !valid(en) || (de != null && !valid(de)) || (ar != null && !valid(ar))) {
            throw new IllegalArgumentException("Localized names must be trimmed text of 1 to 512 characters");
        }
    }

    private static boolean valid(String text) {
        return text.length() <= MAX_LENGTH && text.matches(PATTERN);
    }
}
