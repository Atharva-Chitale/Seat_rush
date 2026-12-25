package com.seatrush.seatrush;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

// GET /events: the live feed for the "behind the scenes" drawer (Server-Sent Events).
// Not under /seats, so the rate limiter does not count it.
@RestController
public class EventsController {

    private final LiveEvents liveEvents;

    public EventsController(LiveEvents liveEvents) {
        this.liveEvents = liveEvents;
    }

    @GetMapping(path = "/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter events() {
        return liveEvents.subscribe();
    }
}
