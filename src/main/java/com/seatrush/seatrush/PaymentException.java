package com.seatrush.seatrush;

// Every "no" the payment rules can say. ApiExceptionHandler turns the Reason into an HTTP status.
public class PaymentException extends RuntimeException {

    public enum Reason {
        IN_PROGRESS,  // same key is being processed right now (double-click)  -> 409
        DECLINED,     // the bank said no; no money taken                        -> 402
        KEY_REUSED,   // same key sent for a DIFFERENT seat or user              -> 422
        REFUNDED      // charged, but the seat couldn't be booked; money returned -> 409
    }

    private final Reason reason;

    public PaymentException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    public Reason getReason() {
        return reason;
    }
}
