package com.seatrush.seatrush;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

// A little alarm clock. Every few seconds it asks the service to give back
// seats whose 5-minute hold has run out.
@Component
public class HoldExpiryJob {

    private static final Logger log = LoggerFactory.getLogger(HoldExpiryJob.class);

    private final SeatService seatService;

    public HoldExpiryJob(SeatService seatService) {
        this.seatService = seatService;
    }

    @Scheduled(fixedDelayString = "${seatrush.hold-release-interval-ms:5000}")
    public void releaseExpiredHolds() {
        int released = seatService.releaseExpiredHolds();
        if (released > 0) {
            log.info("Released {} expired hold(s)", released);
        }
    }
}
