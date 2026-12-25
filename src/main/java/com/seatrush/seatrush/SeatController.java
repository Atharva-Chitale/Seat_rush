package com.seatrush.seatrush;

import java.util.List;

import org.springframework.cache.CacheManager;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

// The ticket window: only receives requests and passes them to the service.
// Errors are turned into HTTP answers by ApiExceptionHandler, so no try/catch here.
@RestController
@RequestMapping("/seats")
public class SeatController {

    private final SeatService seatService;
    private final PaymentService paymentService;
    private final CacheManager cacheManager;
    private final LiveEvents events;

    public SeatController(SeatService seatService, PaymentService paymentService,
                          CacheManager cacheManager, LiveEvents events) {
        this.seatService = seatService;
        this.paymentService = paymentService;
        this.cacheManager = cacheManager;
        this.events = events;
    }

    @GetMapping
    public List<Seat> getAllSeats() {
        // Only for the live log: is the seat map already in Redis? (A miss is logged by the service.)
        var cache = cacheManager.getCache("seats");
        if (cache != null && cache.get("all") != null) {
            events.publish("HIT", "Redis: seat map served from the cache. PostgreSQL not asked");
        }
        return seatService.getAllSeats();
    }

    // AVAILABLE -> HELD for 5 minutes
    @PostMapping("/{number}/hold")
    public Seat hold(@PathVariable String number, @RequestParam String user) {
        return seatService.hold(number, user);
    }

    // HELD -> BOOKED, by paying. The browser makes ONE random Idempotency-Key per payment
    // and sends the same key on every retry, so a retry can never charge twice.
    // (The old /confirm endpoint is gone: nobody can book without paying.)
    @PostMapping("/{number}/pay")
    public PaymentService.PaymentResult pay(@PathVariable String number,
                                            @RequestParam String user,
                                            @RequestHeader("Idempotency-Key") String idempotencyKey) {
        return paymentService.pay(number, user, idempotencyKey);
    }

    // HELD -> AVAILABLE (changed my mind)
    @PostMapping("/{number}/cancel")
    public Seat cancel(@PathVariable String number, @RequestParam String user) {
        return seatService.cancel(number, user);
    }
}
