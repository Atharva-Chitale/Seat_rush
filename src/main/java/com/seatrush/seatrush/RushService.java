package com.seatrush.seatrush;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;

// The "simulate a rush" button: N simulated users try to hold ONE seat at the same moment,
// using the lock the UI picked. Every number in the result is counted, never guessed.
//
// Honest note: the users run as threads INSIDE the server (the same idea as DoubleBookingTest).
// They skip HTTP and the rate limiter on purpose, so the locks are what is being compared.
// (A real browser can't open 1,000 connections at once, and the limiter would stop most of them.)
@Service
public class RushService {

    public enum LockMode { NONE, PESSIMISTIC, OPTIMISTIC, REDIS }

    public record RushResult(String seat, LockMode lock, int users,
                             int toldYouGotIt, int notAvailable, int lockBusy, int versionConflicts,
                             int otherErrors, int doubleBookings, long durationMs, String finalHolder,
                             List<Integer> finishedPer100ms) {
    }

    private static final int THREADS = 100;

    private final SeatService seatService;
    private final SeatRepository seatRepository;
    private final LiveEvents events;
    private final AtomicBoolean running = new AtomicBoolean(false);

    public RushService(SeatService seatService, SeatRepository seatRepository, LiveEvents events) {
        this.seatService = seatService;
        this.seatRepository = seatRepository;
        this.events = events;
    }

    public RushResult run(String seatNumber, int users, LockMode lock) {
        if (users < 2 || users > 1000) {
            throw new IllegalArgumentException("users must be between 2 and 1000");
        }
        if (!running.compareAndSet(false, true)) {
            throw new IllegalStateException("A rush is already running. Wait for it to finish.");
        }
        try {
            Seat seat = seatRepository.findById(seatNumber)
                    .orElseThrow(() -> new SeatException(SeatException.Reason.NOT_FOUND, "Seat " + seatNumber + " does not exist"));
            if (seat.getStatus() != SeatStatus.AVAILABLE) {
                throw new SeatException(SeatException.Reason.NOT_AVAILABLE,
                        seatNumber + " is " + seat.getStatus().name().toLowerCase() + ", pick an open seat");
            }

            events.publish("RUSH", "Rush started: " + users + " users try to grab " + seatNumber
                    + " at the same moment (" + lockName(lock) + ")");

            AtomicInteger told = new AtomicInteger();
            AtomicInteger notAvailable = new AtomicInteger();
            AtomicInteger lockBusy = new AtomicInteger();
            AtomicInteger versionConflicts = new AtomicInteger();
            AtomicInteger other = new AtomicInteger();
            long[] finishedAt = new long[users];
            CountDownLatch startGun = new CountDownLatch(1);
            long start;

            try (ExecutorService pool = Executors.newFixedThreadPool(THREADS)) {
                for (int i = 0; i < users; i++) {
                    final int n = i;
                    pool.submit(() -> {
                        try {
                            startGun.await();
                            events.quietly(() -> attempt(lock, seatNumber, "rush-user-" + (n + 1)));
                            told.incrementAndGet();
                        } catch (SeatException e) {
                            if (e.getMessage().contains("busy")) {
                                lockBusy.incrementAndGet();       // Redis lock was taken
                            } else {
                                notAvailable.incrementAndGet();   // saw the seat already held
                            }
                        } catch (OptimisticLockingFailureException e) {
                            versionConflicts.incrementAndGet();   // lost at the @Version check
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        } catch (Exception e) {
                            other.incrementAndGet();
                        } finally {
                            finishedAt[n] = System.nanoTime();
                        }
                    });
                }
                start = System.nanoTime();
                startGun.countDown(); // everyone go!
            } // closing the pool waits for every user to finish

            long end = System.nanoTime();
            long durationMs = (end - start) / 1_000_000;

            // How many users finished in each 100 ms slice (for the chart).
            int slices = (int) Math.max(1, (end - start) / 100_000_000 + 1);
            List<Integer> perSlice = new ArrayList<>();
            for (int s = 0; s < slices; s++) {
                perSlice.add(0);
            }
            for (long t : finishedAt) {
                int s = (int) Math.min(slices - 1, Math.max(0, (t - start) / 100_000_000));
                perSlice.set(s, perSlice.get(s) + 1);
            }

            String finalHolder = seatRepository.findById(seatNumber).map(Seat::getHeldBy).orElse(null);
            int doubleBookings = Math.max(0, told.get() - 1);

            RushResult result = new RushResult(seatNumber, lock, users, told.get(), notAvailable.get(),
                    lockBusy.get(), versionConflicts.get(), other.get(), doubleBookings, durationMs,
                    finalHolder, perSlice);

            events.publish("RUSH", "Rush on " + seatNumber + " done in " + durationMs + " ms ("
                    + lockName(lock) + "): " + (told.get() == 1
                            ? "only 1 user got the seat. Correct."
                            : told.get() + " users were told they got the seat. " + doubleBookings + " double bookings!"));
            return result;
        } finally {
            running.set(false);
        }
    }

    private static String lockName(LockMode lock) {
        return switch (lock) {
            case NONE -> "no lock";
            case PESSIMISTIC -> "pessimistic lock";
            case OPTIMISTIC -> "optimistic lock";
            case REDIS -> "Redis lock";
        };
    }

    private Object attempt(LockMode lock, String seat, String user) {
        switch (lock) {
            case NONE -> seatService.holdWithoutLock(seat, user);
            case PESSIMISTIC -> seatService.holdWithPessimisticLock(seat, user);
            case OPTIMISTIC -> seatService.hold(seat, user);
            case REDIS -> seatService.holdWithRedisLock(seat, user);
        }
        return null;
    }
}
