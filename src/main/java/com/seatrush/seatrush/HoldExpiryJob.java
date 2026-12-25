package com.seatrush.seatrush;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

// A little alarm clock. Every few seconds it asks the service to give back
// seats whose 5-minute hold has run out.
@Component
public class HoldExpiryJob {

    private static final Logger log = LoggerFactory.getLogger(HoldExpiryJob.class);

    private final SeatService seatService;
    private final CacheManager cacheManager;
    private final LiveEvents events;

    public HoldExpiryJob(SeatService seatService, CacheManager cacheManager, LiveEvents events) {
        this.seatService = seatService;
        this.cacheManager = cacheManager;
        this.events = events;
    }

    @Scheduled(fixedDelayString = "${seatrush.hold-release-interval-ms:5000}")
    public void releaseExpiredHolds() {
        int released = seatService.releaseExpiredHolds();
        if (released > 0) {
            // Only clear the cached seat map when something actually changed
            // (it used to be cleared every 5 seconds, even when nothing was released).
            Cache seats = cacheManager.getCache("seats");
            if (seats != null) {
                seats.evict("all");
            }
            log.info("Released {} expired hold(s)", released);
            events.publish("DB", "PostgreSQL: one UPDATE set " + released + " expired seat(s) back to AVAILABLE");
            events.publish("REDIS", "Redis: deleted the cached seat map");
            events.publish("EXPIRY", released + (released == 1 ? " unpaid hold" : " unpaid holds")
                    + " ran out of time. Open for everyone again.");
        }
    }
}
