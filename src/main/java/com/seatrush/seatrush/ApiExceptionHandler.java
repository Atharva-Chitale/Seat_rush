package com.seatrush.seatrush;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import jakarta.servlet.http.HttpServletRequest;

// One place that turns every "no" into the right HTTP answer.
// Without it, each controller method would need its own try/catch.
// Every refusal is also reported to the live feed, so the UI can show it.
@RestControllerAdvice
public class ApiExceptionHandler {

    private final LiveEvents events;

    public ApiExceptionHandler(LiveEvents events) {
        this.events = events;
    }

    @ExceptionHandler(SeatException.class)
    public ProblemDetail handleSeatException(SeatException e, HttpServletRequest request) {
        HttpStatus status = switch (e.getReason()) {
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case NOT_YOUR_HOLD -> HttpStatus.FORBIDDEN;
            case NOT_AVAILABLE, HOLD_EXPIRED -> HttpStatus.CONFLICT;
        };
        return answer(status, e.getMessage(), request);
    }

    @ExceptionHandler(PaymentException.class)
    public ProblemDetail handlePaymentException(PaymentException e, HttpServletRequest request) {
        HttpStatus status = switch (e.getReason()) {
            case DECLINED -> HttpStatus.PAYMENT_REQUIRED;          // 402
            case KEY_REUSED -> HttpStatus.UNPROCESSABLE_CONTENT;   // 422
            case IN_PROGRESS, REFUNDED -> HttpStatus.CONFLICT;     // 409
        };
        return answer(status, e.getMessage(), request);
    }

    // Bad input, e.g. /bank/settings?failureRate=5
    @ExceptionHandler(IllegalArgumentException.class)
    public ProblemDetail handleBadInput(IllegalArgumentException e, HttpServletRequest request) {
        return answer(HttpStatus.BAD_REQUEST, e.getMessage(), request);
    }

    // Something is busy, e.g. a rush simulation is already running.
    @ExceptionHandler(IllegalStateException.class)
    public ProblemDetail handleBusy(IllegalStateException e, HttpServletRequest request) {
        return answer(HttpStatus.CONFLICT, e.getMessage(), request);
    }

    // Optimistic lock: someone else saved this seat a moment before us.
    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ProblemDetail handleOptimisticLock(OptimisticLockingFailureException e, HttpServletRequest request) {
        return answer(HttpStatus.CONFLICT, "Seat was just taken by someone else", request);
    }

    // Database safety net: a UNIQUE rule refused a duplicate row.
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ProblemDetail handleDataIntegrity(DataIntegrityViolationException e, HttpServletRequest request) {
        return answer(HttpStatus.CONFLICT, "Seat is already booked", request);
    }

    private ProblemDetail answer(HttpStatus status, String detail, HttpServletRequest request) {
        events.publish(String.valueOf(status.value()),
                "Refused (" + status.value() + "): " + detail + ". Request was " + request.getMethod() + " " + request.getRequestURI());
        return ProblemDetail.forStatusAndDetail(status, detail);
    }
}
