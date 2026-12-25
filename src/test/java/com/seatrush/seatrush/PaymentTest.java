package com.seatrush.seatrush;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

// Step 7: paying is safe. No dice in tests: each test sets the bank to "always works"
// or "always fails", so the result is the same on every run.
@SpringBootTest(properties = {
        "seatrush.hold-duration=PT2S",
        "seatrush.hold-release-interval-ms=600000"
})
class PaymentTest {

    private static final String[] TEST_SEATS = { "J6", "J7", "J8", "J9", "J10" };

    @Autowired
    private PaymentService paymentService;

    @Autowired
    private SeatService seatService;

    @Autowired
    private SeatRepository seatRepository;

    @Autowired
    private BookingRepository bookingRepository;

    @Autowired
    private PaymentRepository paymentRepository;

    @Autowired
    private FakePaymentGateway bank;

    @BeforeEach
    void reset() {
        bank.setFailureRate(0.0); // always works, unless a test changes it
        bank.setDelayMs(300);     // slow enough for a double-click to overlap
        for (String number : TEST_SEATS) {
            paymentRepository.deleteBySeatNumber(number);
            bookingRepository.deleteBySeatNumber(number);
            Seat seat = seatRepository.findById(number).orElseThrow();
            seat.release();
            seatRepository.save(seat);
        }
    }

    private static String newKey() {
        return UUID.randomUUID().toString();
    }

    @Test
    void pay_chargesOnce_andBooksTheSeat() {
        seatService.hold("J6", "riya");
        String key = newKey();

        PaymentService.PaymentResult result = paymentService.pay("J6", "riya", key);

        assertEquals(PaymentStatus.SUCCEEDED, result.status());
        assertFalse(result.replayed());
        assertEquals(SeatStatus.BOOKED, seatRepository.findById("J6").orElseThrow().getStatus());
        assertEquals(1, bank.chargeCountFor(key));
    }

    // Riya's Wi-Fi dropped after paying, so she clicks again with the SAME key.
    @Test
    void retryWithSameKey_getsTheSavedAnswer_andIsNotChargedAgain() {
        seatService.hold("J7", "riya");
        String key = newKey();

        paymentService.pay("J7", "riya", key);
        PaymentService.PaymentResult retry = paymentService.pay("J7", "riya", key);

        assertEquals(PaymentStatus.SUCCEEDED, retry.status());
        assertTrue(retry.replayed());
        assertEquals(1, bank.chargeCountFor(key));
    }

    // Double-click: 10 identical requests (same key) at the same moment.
    @Test
    void doubleClick_sameKeyAtTheSameMoment_chargesOnlyOnce() throws InterruptedException {
        seatService.hold("J8", "riya");
        String key = newKey();

        AtomicInteger succeeded = new AtomicInteger();
        AtomicInteger inProgress = new AtomicInteger();
        CountDownLatch startGun = new CountDownLatch(1);

        try (ExecutorService pool = Executors.newFixedThreadPool(10)) {
            for (int i = 0; i < 10; i++) {
                pool.submit(() -> {
                    try {
                        startGun.await();
                        paymentService.pay("J8", "riya", key);
                        succeeded.incrementAndGet();
                    } catch (PaymentException e) {
                        if (e.getReason() == PaymentException.Reason.IN_PROGRESS) {
                            inProgress.incrementAndGet();
                        }
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                });
            }
            startGun.countDown();
        }

        System.out.println(">>> [double-click] succeeded: " + succeeded.get()
                + ", told 'in progress': " + inProgress.get()
                + ", bank charges: " + bank.chargeCountFor(key));
        assertEquals(1, succeeded.get());
        assertEquals(9, inProgress.get());
        assertEquals(1, bank.chargeCountFor(key));
    }

    @Test
    void declinedPayment_takesNoMoney_andKeepsTheHold() {
        seatService.hold("J9", "riya");
        bank.setFailureRate(1.0); // the bank always says no
        String key = newKey();

        PaymentException e = assertThrows(PaymentException.class, () -> paymentService.pay("J9", "riya", key));

        assertEquals(PaymentException.Reason.DECLINED, e.getReason());
        assertEquals(0, bank.chargeCountFor(key));
        assertEquals(SeatStatus.HELD, seatRepository.findById("J9").orElseThrow().getStatus());

        // She tries again: a NEW attempt, so a NEW key, and this time the bank says yes.
        bank.setFailureRate(0.0);
        String secondKey = newKey();
        assertEquals(PaymentStatus.SUCCEEDED, paymentService.pay("J9", "riya", secondKey).status());
        assertEquals(1, bank.chargeCountFor(secondKey));
    }

    @Test
    void someoneElse_cannotPayForRiyasHold_andNothingIsCharged() {
        seatService.hold("J10", "riya");
        String key = newKey();

        SeatException e = assertThrows(SeatException.class, () -> paymentService.pay("J10", "aman", key));

        assertEquals(SeatException.Reason.NOT_YOUR_HOLD, e.getReason());
        assertEquals(0, bank.chargeCountFor(key));
    }

    // The bank is so slow that Riya's 2-second hold runs out while it works.
    // The money was taken, but the seat can't be booked -> it must be refunded.
    @Test
    void holdExpiresWhileBankIsSlow_moneyIsRefunded() {
        seatService.hold("J6", "riya");
        bank.setDelayMs(2500);
        String key = newKey();

        PaymentException e = assertThrows(PaymentException.class, () -> paymentService.pay("J6", "riya", key));

        assertEquals(PaymentException.Reason.REFUNDED, e.getReason());
        assertEquals(1, bank.chargeCountFor(key));
        assertTrue(bank.getLedger().stream()
                .anyMatch(entry -> entry.type().equals("REFUND") && entry.idempotencyKey().equals(key)));
        assertFalse(bookingRepository.existsBySeatNumber("J6"));
    }
}
