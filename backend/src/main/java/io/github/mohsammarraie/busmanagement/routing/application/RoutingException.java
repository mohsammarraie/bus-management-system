package io.github.mohsammarraie.busmanagement.routing.application;

public final class RoutingException extends RuntimeException {
    public enum Reason { STOP_NOT_FOUND, ROUTE_NOT_FOUND, STOP_VERSION_CONFLICT, ROUTE_VERSION_CONFLICT, ROUTE_STOPS_INVALID }

    private final Reason reason;

    public RoutingException(Reason reason) {
        super(reason.name());
        this.reason = reason;
    }

    public Reason reason() { return reason; }
}
