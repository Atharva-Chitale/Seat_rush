package com.seatrush.seatrush;

import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

// Asks Redis: "may this person make one more request?"
// The real work (refill + take a token) happens inside token_bucket.lua, in one go.
@Component
public class RateLimiter {

    // The answer we give back to whoever asks.
    public record Decision(boolean allowed, long waitMs) {
    }

    private final StringRedisTemplate redis;
    private final DefaultRedisScript<List> script;
    private final int capacity;
    private final double refillPerSecond;

    public RateLimiter(StringRedisTemplate redis,
                       @Value("${seatrush.rate-limit.capacity:10}") int capacity,
                       @Value("${seatrush.rate-limit.refill-per-second:2}") double refillPerSecond) {
        this.redis = redis;
        this.capacity = capacity;
        this.refillPerSecond = refillPerSecond;

        // Load the Lua file once, when the app starts.
        this.script = new DefaultRedisScript<>();
        this.script.setLocation(new ClassPathResource("scripts/token_bucket.lua"));
        this.script.setResultType(List.class);
    }

    // who = the label for one person's jar (we will use their IP address).
    public Decision tryAcquire(String who) {
        List<?> result = redis.execute(
                script,
                List.of("rate:" + who),             // KEYS[1]
                String.valueOf(capacity),           // ARGV[1]
                String.valueOf(refillPerSecond));   // ARGV[2]

        boolean allowed = ((Number) result.get(0)).longValue() == 1;
        long waitMs = ((Number) result.get(1)).longValue();
        return new Decision(allowed, waitMs);
    }
}