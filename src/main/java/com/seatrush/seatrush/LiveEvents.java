package com.seatrush.seatrush;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

// The "behind the scenes" news feed. Any part of the app can publish a short event
// ("riya holds B5", "429 for 127.0.0.1", "bank charged ₹200"). Every open browser
// receives it at once over Server-Sent Events (SSE): one long HTTP response that the
// server keeps writing lines into. Like a live ticker.
@Component
public class LiveEvents {

    public record Event(long id, Instant at, String type, String text) {
    }

    private static final int KEEP = 200; // a new browser first gets the last 200 events

    private final Deque<Event> recent = new ArrayDeque<>();
    private final List<SseEmitter> listeners = new CopyOnWriteArrayList<>();
    private final AtomicLong ids = new AtomicLong();

    // While the rush simulator runs, 1,000 users would flood the feed with one event each.
    // Work done inside quietly(...) publishes nothing; the rush publishes one summary instead.
    private static final ThreadLocal<Boolean> QUIET = ThreadLocal.withInitial(() -> false);

    public void publish(String type, String text) {
        if (QUIET.get()) {
            return;
        }
        Event event = new Event(ids.incrementAndGet(), Instant.now(), type, text);
        synchronized (recent) {
            Event last = recent.peekLast();
            if (last != null && last.type().equals(type) && last.text().equals(text)) {
                recent.removeLast(); // the page merges repeats too: keep only the newest copy
            }
            recent.addLast(event);
            if (recent.size() > KEEP) {
                recent.removeFirst();
            }
        }
        for (SseEmitter listener : listeners) {
            try {
                listener.send(SseEmitter.event().name("ev").data(event));
            } catch (Exception e) {
                listeners.remove(listener); // that browser tab was closed
            }
        }
    }

    // A browser opens GET /events: keep the response open forever and send events into it.
    public SseEmitter subscribe() {
        SseEmitter emitter = new SseEmitter(0L); // 0 = never time out
        emitter.onCompletion(() -> listeners.remove(emitter));
        emitter.onTimeout(() -> listeners.remove(emitter));
        emitter.onError(e -> listeners.remove(emitter));

        List<Event> history;
        synchronized (recent) {
            history = List.copyOf(recent);
        }
        try {
            for (Event event : history) {
                emitter.send(SseEmitter.event().name("ev").data(event));
            }
            listeners.add(emitter);
        } catch (IOException e) {
            emitter.completeWithError(e);
        }
        return emitter;
    }

    public <T> T quietly(Supplier<T> work) {
        QUIET.set(true);
        try {
            return work.get();
        } finally {
            QUIET.set(false);
        }
    }
}
