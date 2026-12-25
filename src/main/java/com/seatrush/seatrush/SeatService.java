package com.seatrush.seatrush;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import com.seatrush.seatrush.SeatException.Reason;

@Service
public class SeatService {

    private final SeatRepository seatRepository;
    private final BookingRepository bookingRepository;
    private final RedisSeatLock redisSeatLock;
    private final TransactionTemplate transactionTemplate;
    private final LiveEvents events;
    private final Duration holdDuration;

    public SeatService(SeatRepository seatRepository,
                       BookingRepository bookingRepository,
                       RedisSeatLock redisSeatLock,
                       TransactionTemplate transactionTemplate,
                       LiveEvents events,
                       @Value("${seatrush.hold-duration:PT5M}") Duration holdDuration) {
        this.seatRepository = seatRepository;
        this.bookingRepository = bookingRepository;
        this.redisSeatLock = redisSeatLock;
        this.transactionTemplate = transactionTemplate;
        this.events = events;
        this.holdDuration = holdDuration;
    }

    // The body only runs on a cache MISS (on a hit, @Cacheable returns the Redis copy and
    // never calls it), so this event shows exactly when PostgreSQL was really asked.
    @Cacheable(value = "seats", key = "'all'")
    public List<Seat> getAllSeats() {
        List<Seat> seats = seatRepository.findAll();
        events.publish("CACHE", "Seat map was not in the Redis cache, so it was read from PostgreSQL ("
                + seats.size() + " seats)");
        events.publish("REDIS", "Redis: saved the seat map in the cache for 60 s");
        return seats;
    }

    // HOLD with the OPTIMISTIC lock (used by the API).
    // No waiting: everyone can look; the version check lets only one save win.
    @CacheEvict(value = "seats", key = "'all'")
    @Transactional
    public Seat hold(String number, String user) {
        Seat seat = applyHold(findSeat(number), user);
        cacheCleared();
        events.publish("HOLD", user + " is now holding " + number + " (optimistic lock)");
        return seat;
    }

    // HOLD with the PESSIMISTIC lock (kept to compare the locks, and for the rush switch).
    // The row is locked first; others wait in line until this transaction ends.
    @CacheEvict(value = "seats", key = "'all'")
    @Transactional
    public Seat holdWithPessimisticLock(String number, String user) {
        Seat seat = seatRepository.findByNumberForUpdate(number)
                .orElseThrow(() -> seatNotFound(number));
        events.publish("DB", "PostgreSQL: SELECT ... FOR UPDATE locked row " + number + ". Others wait until commit");
        Seat held = applyHold(seat, user);
        cacheCleared();
        events.publish("HOLD", user + " is now holding " + number + " (pessimistic lock)");
        return held;
    }

    // HOLD with the REDIS lock (third method, for comparison and the rush switch).
    // Order matters: take the Redis lock -> run the transaction -> COMMIT -> release the lock.
    // So this method is NOT @Transactional itself: the TransactionTemplate opens and commits
    // the transaction INSIDE the lock.
    @CacheEvict(value = "seats", key = "'all'")
    public Seat holdWithRedisLock(String number, String user) {
        Seat held = redisSeatLock.runLocked(number, () ->
                transactionTemplate.execute(status -> applyHold(findSeat(number), user)));
        cacheCleared();
        events.publish("HOLD", user + " is now holding " + number + " (Redis lock)");
        return held;
    }

    // NO LOCK, only for the rush demo: the step 3 bug, on purpose.
    // Check, then write with a plain UPDATE that skips the @Version check. When many people
    // arrive together, several see "AVAILABLE" and several are told "you got it".
    @CacheEvict(value = "seats", key = "'all'")
    @Transactional
    public void holdWithoutLock(String number, String user) {
        Seat seat = findSeat(number);
        if (seat.getStatus() != SeatStatus.AVAILABLE) {
            throw new SeatException(Reason.NOT_AVAILABLE, "Seat " + number + " is not available");
        }
        seatRepository.forceHold(number, user, Instant.now().plus(holdDuration), SeatStatus.HELD);
    }

    // CONFIRM (after payment): HELD -> BOOKED, only by the holder, only before the hold runs out.
    @CacheEvict(value = "seats", key = "'all'")
    @Transactional
    public Seat confirm(String number, String user) {
        Seat seat = findSeat(number);
        requireValidHold(seat, user);

        seat.book(user);
        // Safety net: booking.seat_number is UNIQUE, so the database refuses a second
        // booking for this seat even if a bug ever let two confirms through.
        // saveAndFlush: run the INSERT now, so a refusal happens before we announce success.
        bookingRepository.saveAndFlush(new Booking(number, user, Instant.now()));
        Seat booked = seatRepository.saveAndFlush(seat);
        events.publish("DB", "PostgreSQL: INSERT booking for " + number + " (unique rule OK), UPDATE seat to BOOKED");
        cacheCleared();
        events.publish("BOOK", number + " is booked for " + user + ". Seat sold.");
        return booked;
    }

    // CANCEL: HELD -> AVAILABLE, only by the holder.
    @CacheEvict(value = "seats", key = "'all'")
    @Transactional
    public Seat cancel(String number, String user) {
        Seat seat = findSeat(number);

        if (seat.getStatus() != SeatStatus.HELD) {
            throw new SeatException(Reason.NOT_AVAILABLE, "Seat " + number + " is not held");
        }
        if (!user.equals(seat.getHeldBy())) {
            throw new SeatException(Reason.NOT_YOUR_HOLD, "Seat " + number + " is held by someone else");
        }

        seat.release();
        Seat released = seatRepository.saveAndFlush(seat);
        events.publish("DB", "PostgreSQL: UPDATE seat " + number + " to AVAILABLE");
        cacheCleared();
        events.publish("CANCEL", user + " let go of " + number + ". Open for everyone again.");
        return released;
    }

    // EXPIRY: give back every seat whose hold ran out. Called by HoldExpiryJob every 5 s.
    // Returns how many seats were released. (HoldExpiryJob clears the cache only when
    // something was released, instead of every 5 seconds.)
    @Transactional
    public int releaseExpiredHolds() {
        return seatRepository.releaseHoldsExpiredBefore(Instant.now(), SeatStatus.HELD, SeatStatus.AVAILABLE);
    }

    // CHECK ONLY: is this a valid hold for this user right now? Changes nothing.
    // PaymentService calls this BEFORE taking any money.
    @Transactional(readOnly = true)
    public void checkHold(String number, String user) {
        requireValidHold(findSeat(number), user);
        events.publish("DB", "PostgreSQL: read " + number + ". Held by " + user + " and not expired, OK to charge");
    }

    // --- helpers ---

    // The three rules for paying: the seat is HELD, by this user, and the hold hasn't run out.
    private void requireValidHold(Seat seat, String user) {
        String number = seat.getNumber();
        if (seat.getStatus() != SeatStatus.HELD) {
            throw new SeatException(Reason.NOT_AVAILABLE, "Seat " + number + " is not held");
        }
        if (!user.equals(seat.getHeldBy())) {
            throw new SeatException(Reason.NOT_YOUR_HOLD, "Seat " + number + " is held by someone else");
        }
        if (Instant.now().isAfter(seat.getHoldExpiresAt())) {
            throw new SeatException(Reason.HOLD_EXPIRED, "Hold on " + number + " expired");
        }
    }

    // saveAndFlush: the UPDATE (with "and version = ?") runs NOW, inside this method, so a
    // lost optimistic race throws here, before any "success" event is published.
    private Seat applyHold(Seat seat, String user) {
        if (seat.getStatus() != SeatStatus.AVAILABLE) {
            throw new SeatException(Reason.NOT_AVAILABLE, "Seat " + seat.getNumber() + " is not available");
        }
        seat.hold(user, Instant.now().plus(holdDuration));
        Seat saved = seatRepository.saveAndFlush(seat);
        events.publish("DB", "PostgreSQL: UPDATE seat " + seat.getNumber() + " to HELD by " + user
                + " (version unchanged, so the save won; version +1)");
        return saved;
    }

    // @CacheEvict deletes the cached seat map when the method returns; say so in the log.
    private void cacheCleared() {
        events.publish("REDIS", "Redis: deleted the cached seat map (a seat changed). Next read goes to PostgreSQL");
    }

    private Seat findSeat(String number) {
        return seatRepository.findById(number).orElseThrow(() -> seatNotFound(number));
    }

    private SeatException seatNotFound(String number) {
        return new SeatException(Reason.NOT_FOUND, "Seat " + number + " does not exist");
    }
}
