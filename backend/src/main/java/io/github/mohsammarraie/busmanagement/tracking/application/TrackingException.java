package io.github.mohsammarraie.busmanagement.tracking.application;

import org.springframework.http.HttpStatus;

public final class TrackingException extends RuntimeException {
    public enum Reason {
        LOCATION_TIMESTAMP_INVALID(HttpStatus.BAD_REQUEST, "The position was captured outside the accepted time window."),
        LOCATION_OUT_OF_ORDER(HttpStatus.CONFLICT, "The position is older than the latest position."),
        LOCATION_SAMPLE_CONFLICT(HttpStatus.CONFLICT, "That capture time already identifies a different position."),
        LOCATION_TRIP_ENDED(HttpStatus.CONFLICT, "This trip has ended."),
        LOCATION_RATE_LIMITED(HttpStatus.TOO_MANY_REQUESTS, "Wait before publishing another position.");

        public final HttpStatus status;
        public final String detail;

        Reason(HttpStatus status, String detail) {
            this.status = status;
            this.detail = detail;
        }
    }

    private final Reason reason;

    public TrackingException(Reason reason) {
        super(reason.detail);
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
