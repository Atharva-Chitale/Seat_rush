package com.seatrush.seatrush;

import java.util.Map;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

// POST /seats/reset. It lives under /seats on purpose, so the rate limiter guards it too:
// on the public site nobody can spam resets.
@RestController
public class ResetController {

    private final ResetService resetService;

    public ResetController(ResetService resetService) {
        this.resetService = resetService;
    }

    @PostMapping("/seats/reset")
    public Map<String, Integer> reset() {
        return Map.of("seatsReset", resetService.resetAll());
    }
}
