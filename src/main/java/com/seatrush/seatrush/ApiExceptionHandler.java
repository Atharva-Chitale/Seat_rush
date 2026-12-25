package com.seatrush.seatrush;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

// One place that turns every "no" into the right HTTP answer.
// Without it, each controller method would need its own try/catch.
@RestControllerAdvice
public class ApiExceptionHandler {

    @ExceptionHandler(SeatException.class)
    public ProblemDetail handleSeatException(SeatException e) {
        HttpStatus status = switch (e.getReason()) {
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case NOT_YOUR_HOLD -> HttpStatus.FORBIDDEN;
            case NOT_AVAILABLE, HOLD_EXPIRED -> HttpStatus.CONFLICT;
        };
        return ProblemDetail.forStatusAndDetail(status, e.getMessage());
    }

    // Optimistic lock: someone else saved this seat a moment before us.
    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ProblemDetail handleOptimisticLock(OptimisticLockingFailureException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
                "Someone else changed this seat at the same moment. Please pick again.");
    }

    // Database safety net: the UNIQUE rule on booking.seat_number refused a second booking.
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ProblemDetail handleDataIntegrity(DataIntegrityViolationException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
                "This seat has already been booked.");
    }
}
