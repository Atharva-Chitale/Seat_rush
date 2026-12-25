package com.seatrush.seatrush;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;

// 1,000 users try to grab seat J12 at the same moment.
// Each test must end with exactly ONE winner.
@SpringBootTest
class DoubleBookingTest {

    private static final String SEAT = "J12";
    private static final int USERS = 1000;
    private static final int THREADS = 100;

    @Autowired
    private SeatService seatService;

    @Autowired
    private SeatRepository seatRepository;

    @Autowired
    private BookingRepository bookingRepository;

    // Lock 1: pessimistic (SELECT ... FOR UPDATE). Everyone queues for the row.
    @Test
    void pessimisticLock_onlyOneUserGetsTheSeat() {
        RaceResult result = race("pessimistic", user -> seatService.holdWithPessimisticLock(SEAT, user));
        assertEquals(1, result.winners());
    }

    // Lock 2: optimistic (@Version). Nobody waits; only the first save wins.
    @Test
    void optimisticLock_onlyOneUserGetsTheSeat() {
        RaceResult result = race("optimistic", user -> seatService.hold(SEAT, user));
        assertEquals(1, result.winners());
    }

    // Lock 3: Redis lock (SET NX PX). Losers are turned away by Redis before PostgreSQL.
    // The Seat entity still has @Version, so to prove REDIS did the work we also check
    // that no loser was stopped by the optimistic check: optimisticLosses must be 0.
    @Test
    void redisLock_onlyOneUserGetsTheSeat() {
        RaceResult result = race("redis", user -> seatService.holdWithRedisLock(SEAT, user));
        assertEquals(1, result.winners());
        assertEquals(0, result.optimisticLosses());
    }

    // Safety net alone: no Java check at all, everyone just INSERTs a booking row.
    // The UNIQUE rule on booking.seat_number must still let only one through.
    @Test
    void databaseUniqueRule_aloneStopsADoubleBooking() {
        RaceResult result = race("unique-rule",
                user -> bookingRepository.saveAndFlush(new Booking(SEAT, user, Instant.now())));
        assertEquals(1, result.winners());
    }

    // What one race produced: how many won, and how many lost because of the @Version check.
    private record RaceResult(int winners, int optimisticLosses) {
    }

    private RaceResult race(String label, Consumer<String> attempt) {
        resetSeat();

        AtomicInteger winners = new AtomicInteger();
        AtomicInteger optimisticLosses = new AtomicInteger();
        CountDownLatch startGun = new CountDownLatch(1);
        long start;

        try (ExecutorService pool = Executors.newFixedThreadPool(THREADS)) {
            for (int i = 1; i <= USERS; i++) {
                String user = "user" + i;
                pool.submit(() -> {
                    try {
                        startGun.await();
                        attempt.accept(user);
                        winners.incrementAndGet();
                    } catch (OptimisticLockingFailureException e) {
                        optimisticLosses.incrementAndGet(); // lost at the @Version check
                    } catch (SeatException | DataIntegrityViolationException e) {
                        // Lost the race: expected for 999 users.
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                });
            }
            start = System.currentTimeMillis();
            startGun.countDown(); // everyone go!
        } // closing the pool waits for every task to finish

        long took = System.currentTimeMillis() - start;
        System.out.println(">>> [" + label + "] winners for " + SEAT + ": " + winners.get()
                + ", lost at @Version check: " + optimisticLosses.get()
                + " (took " + took + " ms)");

        resetSeat();
        return new RaceResult(winners.get(), optimisticLosses.get());
    }

    // Put J12 back to AVAILABLE and remove any booking row, so every test starts clean.
    private void resetSeat() {
        bookingRepository.deleteBySeatNumber(SEAT);
        Seat seat = seatRepository.findById(SEAT).orElseThrow();
        seat.release();
        seatRepository.save(seat);
    }
}
