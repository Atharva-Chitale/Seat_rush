# SeatRush

A flash-sale seat booking backend. Many people try to book the same few seats in the same second. SeatRush has to:

- **sell each seat exactly once**
- **never charge anyone twice**
- **stay up** when one client floods it with requests

Built with Java 21, Spring Boot 4, PostgreSQL and Redis. It includes a seat-map page with a live view of what the server is doing.

**Live demo:** https://seatrush-2yox.onrender.com
(Free hosting: after 15 minutes without visitors the server sleeps, so the first visit can take about a minute.)

---

## What it does

| Feature | How |
|---|---|
| Hold a seat for 5 minutes, then pay | Seat states `AVAILABLE → HELD → BOOKED`. A scheduled job releases unpaid holds |
| No double booking | Optimistic lock (`@Version`) in the API. Pessimistic lock (`SELECT … FOR UPDATE`) and a Redis lock (`SET NX PX` + Lua unlock) are kept for comparison. A `UNIQUE` rule on `booking.seat_number` is the final safety net |
| No double charge | `Idempotency-Key` header. A `PENDING` payment row is saved before calling the bank (the key is `UNIQUE`). A retry gets the saved answer. If the booking fails after charging, the customer is refunded |
| Rate limiting | Token bucket per client IP in Redis (Lua script, 10 tokens, refills 2/s). Over the limit: `429` with `Retry-After` |
| Fast seat map | Cached in Redis (`@Cacheable`), deleted whenever a seat changes, 60 s TTL as a safety net |
| Live view | Server-Sent Events feed of every step (PostgreSQL, Redis, locks, payments). A rush simulator compares the four lock modes |

## Architecture

![Architecture](docs/images/architecture.png)

What happens when a user holds a seat, file by file:

![Hold flow](docs/images/holdFlow.png)

The three locking methods:

![Locks](docs/images/locks.png)

## Measured results

All on my laptop (PostgreSQL 17 and Redis 8 in Docker) unless noted. These are small local runs, not production benchmarks. Times vary between runs, so compare them within one run.

| Test | Result |
|---|---|
| 1,000 concurrent threads, one seat, **no lock** | 77 threads were told "booked" (one run) |
| Same, with each lock (pessimistic, optimistic, Redis) and with the UNIQUE rule alone | Exactly **1** winner, every run |
| One full run, time to finish the race | Redis lock 709 ms · optimistic 1051 ms · pessimistic 3476 ms |
| 10 threads paying with the same idempotency key (3 runs) | 1 succeeded, 9 told "in progress", **1** charge |
| Rush simulator, 300 users, no lock vs optimistic | 9 double bookings vs 1 winner |
| Live site, 16 requests at once from one machine | 13 allowed, 3 blocked with 429 |

The concurrency tests run threads inside the JVM, not real HTTP traffic. HTTP load tests (k6) are not done yet.

## Bug found in production

The rate limiter worked locally but let every request through online. On Render, requests arrive through Cloudflare, so `getRemoteAddr()` returned a different Cloudflare server address on each request. One client got many token jars. The fix reads the visitor's real IP from the `CF-Connecting-IP` header, and falls back to `getRemoteAddr()` locally. Before the fix: 16 of 16 requests allowed. After: 13 allowed, 3 blocked.

## API

| Request | Purpose |
|---|---|
| `GET /seats` | All 120 seats (rows A–J, seats 1–12) |
| `POST /seats/{n}/hold?user=` | Hold a seat for 5 minutes |
| `POST /seats/{n}/pay?user=` + header `Idempotency-Key` | Pay and book |
| `POST /seats/{n}/cancel?user=` | Release your hold |
| `POST /seats/reset` | Demo: free all seats |
| `GET /bank`, `POST /bank/settings?failureRate=&delayMs=` | Test payment gateway settings and ledger |
| `GET /events` | Live event stream (SSE) |
| `POST /rush?seat=&users=&lock=none\|pessimistic\|optimistic\|redis` | Rush simulator |

Errors use Spring's `ProblemDetail` format:

| Code | Meaning |
|---|---|
| 404 | No such seat |
| 403 | Not your hold |
| 409 | Seat taken, hold expired, or the race was lost |
| 402 | Card declined |
| 422 | Idempotency key reused for a different seat or user |
| 429 | Rate limited |

## Run it locally

You need Docker.

```bash
# Windows PowerShell: $env:DB_PASSWORD="choose-a-password"
export DB_PASSWORD=choose-a-password
docker compose up --build
```

Open http://localhost:8080. This starts the app, PostgreSQL 17 and Redis 8 on a private Docker network.

Run the tests (they need PostgreSQL on port 5433 and Redis on 6379):

```bash
./mvnw test
```

## Deployment

- **App:** a multi-stage Docker image (Maven build stage, small JRE runtime stage, runs as a non-root user) on Render's free web service.
- **Database:** PostgreSQL on Neon (free, SSL required).
- **Redis:** Render Key Value, reached over the internal network.
- **Secrets:** come from environment variables. None are in the repository.

Render's shared build machines were rate-limited by Maven Central (HTTP 429), so `maven-settings.xml` points Maven to Google's mirror of Maven Central.

## Known limitations

- There is no login. The `user` query parameter is the identity, so anyone can act as any name.
- The demo endpoints (`/rush`, `/bank/settings`, `/seats/reset`) are open to any visitor.
- A payment left `PENDING` by a crash between charging and booking is not repaired automatically. A real system would need a reconciliation job.
- There is no waiting room (queue) for traffic far above capacity.
