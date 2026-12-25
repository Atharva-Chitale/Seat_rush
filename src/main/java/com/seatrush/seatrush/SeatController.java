package com.seatrush.seatrush;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

// The ticket window: only receives requests and passes them to the service.
// Errors are turned into HTTP answers by ApiExceptionHandler, so no try/catch here.
@RestController
@RequestMapping("/seats")
public class SeatController {

    private final SeatService seatService;

    public SeatController(SeatService seatService) {
        this.seatService = seatService;
    }

    @GetMapping
    public List<Seat> getAllSeats() {
        return seatService.getAllSeats();
    }

    // AVAILABLE -> HELD for 5 minutes
    @PostMapping("/{number}/hold")
    public Seat hold(@PathVariable String number, @RequestParam String user) {
        return seatService.hold(number, user);
    }

    // HELD -> BOOKED (pay)
    @PostMapping("/{number}/confirm")
    public Seat confirm(@PathVariable String number, @RequestParam String user) {
        return seatService.confirm(number, user);
    }

    // HELD -> AVAILABLE (changed my mind)
    @PostMapping("/{number}/cancel")
    public Seat cancel(@PathVariable String number, @RequestParam String user) {
        return seatService.cancel(number, user);
    }
}
