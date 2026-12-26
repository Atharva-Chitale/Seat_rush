package com.seatrush.seatrush;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

// The guard at the door: runs BEFORE the controller for every /seats request.
// Like Express middleware: return true = next(), return false = stop here.
@Component
public class RateLimitInterceptor implements HandlerInterceptor {

    private final RateLimiter rateLimiter;
    private final LiveEvents events;

    public RateLimitInterceptor(RateLimiter rateLimiter, LiveEvents events) {
        this.rateLimiter = rateLimiter;
        this.events = events;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws Exception {

        // Who is this? We label the jar by the caller's IP address.
        String who = clientIp(request);

        RateLimiter.Decision decision = rateLimiter.tryAcquire(who);
        if (decision.allowed()) {
            // Report actions only; the page's automatic GET /seats every 2 s would flood the feed.
            if (!"GET".equals(request.getMethod())) {
                events.publish("LIMIT", "Redis: took 1 token from rate:" + who + ", so " + request.getMethod() + " "
                        + request.getRequestURI() + " is allowed");
            }
            return true; // token taken -> go on to the controller
        }

        // Jar empty -> answer 429 ourselves and stop.
        long retryAfterSeconds = Math.max(1, (decision.waitMs() + 999) / 1000); // round UP to whole seconds
        events.publish("429", "Rate limiter blocked " + request.getMethod() + " " + request.getRequestURI()
                + ": too many requests from " + who);
        response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        response.setHeader("Retry-After", String.valueOf(retryAfterSeconds));
        response.setContentType("application/problem+json");
        response.getWriter().write(
                "{\"title\":\"Too Many Requests\",\"status\":429,"
              + "\"detail\":\"Too many requests. Retry in " + retryAfterSeconds + "s.\"}");
        return false;
    }

    // Online, a visitor reaches us through Cloudflare, then Render's proxy. getRemoteAddr() then
    // gives a Cloudflare server's address (a different one per request), not the visitor's.
    // Cloudflare puts the visitor's real IP in the CF-Connecting-IP header and overwrites any
    // value the visitor tries to send, so we trust it there.
    // On the laptop nothing sits in between: no header, so we use getRemoteAddr().
    private static String clientIp(HttpServletRequest request) {
        String cloudflareIp = request.getHeader("CF-Connecting-IP");
        if (cloudflareIp != null && !cloudflareIp.isBlank()) {
            return cloudflareIp.trim();
        }
        return request.getRemoteAddr();
    }
}