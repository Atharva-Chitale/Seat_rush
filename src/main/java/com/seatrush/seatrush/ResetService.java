package com.seatrush.seatrush;

import org.springframework.cache.annotation.CacheEvict;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// "Reset the theater" for the demo: all seats open again, bookings and payments gone,
// bank statement empty. Its own class so SeatService and PaymentService don't need
// to know about each other's tables.
@Service
public class ResetService {

    private final SeatRepository seatRepository;
    private final BookingRepository bookingRepository;
    private final PaymentRepository paymentRepository;
    private final FakePaymentGateway bank;
    private final LiveEvents events;

    public ResetService(SeatRepository seatRepository, BookingRepository bookingRepository,
                        PaymentRepository paymentRepository, FakePaymentGateway bank, LiveEvents events) {
        this.seatRepository = seatRepository;
        this.bookingRepository = bookingRepository;
        this.paymentRepository = paymentRepository;
        this.bank = bank;
        this.events = events;
    }

    // One transaction: either everything is reset, or nothing is.
    // @CacheEvict drops the cached seat map so the next GET /seats reads the fresh rows.
    @Transactional
    @CacheEvict(value = "seats", key = "'all'")
    public int resetAll() {
        bookingRepository.deleteAllInBatch();   // one DELETE, not one per row
        paymentRepository.deleteAllInBatch();
        int seats = seatRepository.resetAll(SeatStatus.AVAILABLE);
        bank.clearLedger();
        events.publish("DB", "PostgreSQL: DELETE all bookings and payments, UPDATE " + seats + " seats to AVAILABLE");
        events.publish("REDIS", "Redis: deleted the cached seat map");
        events.publish("RESET", "Reset: all " + seats + " seats are open. Bookings and payments deleted.");
        return seats;
    }
}
