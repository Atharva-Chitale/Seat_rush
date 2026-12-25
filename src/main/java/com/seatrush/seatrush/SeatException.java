package com.seatrush.seatrush;

// One exception for every "no" the seat rules can say.
// The Reason tells the ApiExceptionHandler which HTTP status to send back.
public class SeatException extends RuntimeException {

    public enum Reason {
        NOT_FOUND,      // no such seat                         -> 404
        NOT_AVAILABLE,  // seat is not in the right state        -> 409
        NOT_YOUR_HOLD,  // someone else is holding this seat     -> 403
        HOLD_EXPIRED    // the 5 minutes are over                -> 409
    }

    private final Reason reason;

    public SeatException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    public Reason getReason() {
        return reason;
    }
}
