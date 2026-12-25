package io.github.mohsammarraie.busmanagement.routing.api;

import io.github.mohsammarraie.busmanagement.routing.domain.LocalizedText;
import io.github.mohsammarraie.busmanagement.routing.domain.Stop;

public record StopResponse(long id, LocalizedText name, boolean active, long version) {
    public static StopResponse from(Stop stop) {
        return new StopResponse(stop.getId(), stop.getName(), stop.isActive(), stop.getVersion());
    }
}
