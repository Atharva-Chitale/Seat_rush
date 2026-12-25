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
    private final Duration holdDuration;

    public SeatService(SeatRepository seatRepository,
                       BookingRepository bookingRepository,
                       RedisSeatLock redisSeatLock,
                       TransactionTemplate transactionTemplate,
                       @Value("${seatrush.hold-duration:PT5M}") Duration holdDuration) {
        this.seatRepository = seatRepository;
        this.bookingRepository = bookingRepository;
        this.redisSeatLock = redisSeatLock;
        this.transactionTemplate = transactionTemplate;
        this.holdDuration = holdDuration;
    }
    @Cacheable(value = "seats", key="'all'")
    public List<Seat> getAllSeats() {
        return seatRepository.findAll();
    }

    // HOLD with the OPTIMISTIC lock (used by the API).
    // No waiting: everyone can look; the version check lets only one save win.
    // Losers get OptimisticLockingFailureException when the transaction commits.
    @CacheEvict(value = "seats", key = "'all'")
    @Transactional
    public Seat hold(String number, String user) {
        Seat seat = findSeat(number);
        return applyHold(seat, user);
    }

    // HOLD with the PESSIMISTIC lock (kept to compare the two locks, and for the step 9 switch).
    // The row is locked first; others wait in line until this transaction ends.
    @CacheEvict(value = "seats", key = "'all'")
    @Transactional
    public Seat holdWithPessimisticLock(String number, String user) {
        Seat seat = seatRepository.findByNumberForUpdate(number)
                .orElseThrow(() -> seatNotFound(number));
        return applyHold(seat, user);
    }

    // HOLD with the REDIS lock (third method, for comparison and the step 9 switch).
    // Order matters: take the Redis lock -> run the transaction -> COMMIT -> release the lock.
    // So this method is NOT @Transactional itself: the TransactionTemplate opens and commits
    // the transaction INSIDE the lock. If the lock were released before the commit, the next
    // person could still read the old "AVAILABLE" row.
    @CacheEvict(value = "seats", key = "'all'")
    public Seat holdWithRedisLock(String number, String user) {
        return redisSeatLock.runLocked(number, () ->
                transactionTemplate.execute(status -> applyHold(findSeat(number), user)));
    }

    // CONFIRM (pay): HELD -> BOOKED, only by the holder, only before the hold runs out.
    @CacheEvict(value = "seats", key = "'all'")
    @Transactional
    public Seat confirm(String number, String user) {
        Seat seat = findSeat(number);

        if (seat.getStatus() != SeatStatus.HELD) {
            throw new SeatException(Reason.NOT_AVAILABLE, "Seat " + number + " is not held");
        }
        if (!user.equals(seat.getHeldBy())) {
            throw new SeatException(Reason.NOT_YOUR_HOLD, "Seat " + number + " is held by someone else");
        }
        if (Instant.now().isAfter(seat.getHoldExpiresAt())) {
            throw new SeatException(Reason.HOLD_EXPIRED, "Your hold on seat " + number + " has expired");
        }

        seat.book(user);
        // Safety net: booking.seat_number is UNIQUE, so the database refuses a second
        // booking for this seat even if a bug ever let two confirms through.
        bookingRepository.save(new Booking(number, user, Instant.now()));
        return seatRepository.save(seat);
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
        return seatRepository.save(seat);
    }

    // EXPIRY: give back every seat whose hold ran out. Called by HoldExpiryJob.
    // Returns how many seats were released.
    @CacheEvict(value = "seats", key = "'all'")
    @Transactional
    public int releaseExpiredHolds() {
        return seatRepository.releaseHoldsExpiredBefore(Instant.now(), SeatStatus.HELD, SeatStatus.AVAILABLE);
    }

    // --- helpers ---

    private Seat applyHold(Seat seat, String user) {
        if (seat.getStatus() != SeatStatus.AVAILABLE) {
            throw new SeatException(Reason.NOT_AVAILABLE, "Seat " + seat.getNumber() + " is not available");
        }
        seat.hold(user, Instant.now().plus(holdDuration));
        return seatRepository.save(seat);
    }

    private Seat findSeat(String number) {
        return seatRepository.findById(number).orElseThrow(() -> seatNotFound(number));
    }

    private SeatException seatNotFound(String number) {
        return new SeatException(Reason.NOT_FOUND, "Seat " + number + " does not exist");
    }
}
