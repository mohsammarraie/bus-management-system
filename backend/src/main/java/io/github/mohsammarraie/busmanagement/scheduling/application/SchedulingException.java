package io.github.mohsammarraie.busmanagement.scheduling.application;

import org.springframework.http.HttpStatus;

public final class SchedulingException extends RuntimeException {
    public enum Reason {
        SCHEDULE_NOT_FOUND(HttpStatus.NOT_FOUND, "The schedule does not exist."),
        ROUTE_NOT_FOUND(HttpStatus.NOT_FOUND, "The route does not exist."),
        BUS_NOT_FOUND(HttpStatus.NOT_FOUND, "The bus does not exist."),
        ASSIGNMENT_NOT_FOUND(HttpStatus.NOT_FOUND, "The assignment does not exist."),
        DRIVER_NOT_FOUND(HttpStatus.NOT_FOUND, "The driver has not registered for assignments."),
        ASSIGNMENT_IN_USE(HttpStatus.CONFLICT, "The assignment has a trip and its booking and driver are fixed."),
        TRIP_NOT_FOUND(HttpStatus.NOT_FOUND, "The trip does not exist."),
        TRIP_OUTSIDE_START_WINDOW(HttpStatus.CONFLICT, "The booking is outside its trip start window."),
        ACTIVE_TRIP_CONFLICT(HttpStatus.CONFLICT, "The driver or bus already has an active trip."),
        TRIP_STATE_CONFLICT(HttpStatus.CONFLICT, "The trip has already ended with a different status."),
        SCHEDULE_STOPS_INVALID(HttpStatus.BAD_REQUEST, "Provide every route stop in travel order."),
        SCHEDULE_TIMES_INVALID(HttpStatus.BAD_REQUEST, "Times must strictly increase, start on day zero and span less than 24 hours."),
        SERVICE_DATE_INVALID(HttpStatus.BAD_REQUEST, "Use a service date from 2000 through 9999."),
        SCHEDULE_VERSION_CONFLICT(HttpStatus.CONFLICT, "The schedule has changed. Reload it before trying again."),
        ASSIGNMENT_VERSION_CONFLICT(HttpStatus.CONFLICT, "The assignment has changed. Reload it before trying again."),
        SCHEDULE_IN_USE(HttpStatus.CONFLICT, "The schedule has assignments. Its stop times cannot be replaced and it cannot be deleted."),
        SCHEDULE_INACTIVE(HttpStatus.CONFLICT, "The schedule is inactive."),
        ROUTE_INACTIVE(HttpStatus.CONFLICT, "The route is inactive."),
        BUS_INACTIVE(HttpStatus.CONFLICT, "The bus is inactive."),
        SCHEDULE_DATE_CONFLICT(HttpStatus.CONFLICT, "This schedule already has a bus assignment for that service date."),
        BUS_ASSIGNMENT_CONFLICT(HttpStatus.CONFLICT, "The bus has an assignment that overlaps or touches that time window.");

        public final HttpStatus status;
        public final String detail;

        Reason(HttpStatus status, String detail) {
            this.status = status;
            this.detail = detail;
        }
    }

    private final Reason reason;

    public SchedulingException(Reason reason) {
        super(reason.detail);
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
