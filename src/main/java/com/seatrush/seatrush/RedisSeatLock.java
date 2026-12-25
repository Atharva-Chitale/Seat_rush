package com.seatrush.seatrush;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

// The whiteboard lock. One seat = one line on the board: "lock:seat:J12".
@Component
public class RedisSeatLock {

    // Rule 2: the lock erases itself after 5 seconds, even if our app crashes.
    private static final Duration LOCK_TIME = Duration.ofSeconds(5);

    // Rule 3: "erase it only if it's still MY token", done as one action inside Redis.
    private static final DefaultRedisScript<Long> UNLOCK_SCRIPT = new DefaultRedisScript<>(
            "if redis.call('get', KEYS[1]) == ARGV[1] then "
          + "  return redis.call('del', KEYS[1]) "
          + "else "
          + "  return 0 "
          + "end",
            Long.class);

    private final StringRedisTemplate redis;
    private final LiveEvents events;

    public RedisSeatLock(StringRedisTemplate redis, LiveEvents events) {
        this.redis = redis;
        this.events = events;
    }

    // Take the lock, do the work, always give the lock back.
    public <T> T runLocked(String seatNumber, Supplier<T> work) {
        String key = "lock:seat:" + seatNumber;
        String token = UUID.randomUUID().toString(); // my secret name

        // Rule 1: SET key token NX PX 5000 -> "write only if blank", in one action.
        Boolean gotIt = redis.opsForValue().setIfAbsent(key, token, LOCK_TIME);
        if (Boolean.TRUE.equals(gotIt)) {
            events.publish("REDIS", "Redis: SET " + key + " NX PX 5000 succeeded, lock taken");
        } else {
            throw new SeatException(SeatException.Reason.NOT_AVAILABLE,
                    "Seat " + seatNumber + " is busy, try again");
        }

        try {
            return work.get();          // the real work (the database transaction)
        } finally {
            redis.execute(UNLOCK_SCRIPT, List.of(key), token); // erase my own name
            events.publish("REDIS", "Redis: deleted " + key + ", lock released");
        }
    }
}
