package com.seatrush.seatrush;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

// POST /rush?seat=F6&users=300&lock=optimistic
// lock = none | pessimistic | optimistic | redis
@RestController
public class RushController {

    private final RushService rushService;

    public RushController(RushService rushService) {
        this.rushService = rushService;
    }

    @PostMapping("/rush")
    public RushService.RushResult rush(@RequestParam String seat,
                                       @RequestParam(defaultValue = "300") int users,
                                       @RequestParam(defaultValue = "optimistic") String lock) {
        RushService.LockMode mode;
        try {
            mode = RushService.LockMode.valueOf(lock.toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("lock must be none, pessimistic, optimistic or redis");
        }
        return rushService.run(seat.toUpperCase(), users, mode);
    }
}
