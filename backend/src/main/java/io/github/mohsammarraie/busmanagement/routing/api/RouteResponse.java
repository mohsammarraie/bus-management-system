package io.github.mohsammarraie.busmanagement.routing.api;

import io.github.mohsammarraie.busmanagement.routing.domain.LocalizedText;
import io.github.mohsammarraie.busmanagement.routing.domain.Route;
import java.util.List;

public record RouteResponse(long id, String code, LocalizedText source, LocalizedText destination,
                            boolean active, List<Long> stopIds, long version) {
    public static RouteResponse from(Route route) {
        return new RouteResponse(route.getId(), route.getCode(), route.getSource(), route.getDestination(),
                route.isActive(), route.getStopIds(), route.getVersion());
    }
}
