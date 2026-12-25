package com.seatrush.seatrush;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import com.seatrush.seatrush.PaymentException.Reason;

// Pay for a held seat, safely:
// - the same idempotency key never charges twice (retry after a Wi-Fi drop, double-click)
// - a declined payment takes no money and keeps the hold
// - if the money was taken but the seat can't be booked, the money is refunded
@Service
public class PaymentService {

    // What the API sends back. replayed = true means "you already sent this key; here is the
    // saved answer, nothing new was charged".
    public record PaymentResult(String idempotencyKey, String seatNumber, String userName,
                                long amountRupees, PaymentStatus status, boolean replayed) {

        static PaymentResult of(Payment p, boolean replayed) {
            return new PaymentResult(p.getIdempotencyKey(), p.getSeatNumber(), p.getUserName(),
                    p.getAmountRupees(), p.getStatus(), replayed);
        }
    }

    private final PaymentRepository paymentRepository;
    private final SeatService seatService;
    private final FakePaymentGateway bank;
    private final LiveEvents events;
    private final long priceRupees;

    public PaymentService(PaymentRepository paymentRepository,
                          SeatService seatService,
                          FakePaymentGateway bank,
                          LiveEvents events,
                          @Value("${seatrush.payment.price-rupees:200}") long priceRupees) {
        this.paymentRepository = paymentRepository;
        this.seatService = seatService;
        this.bank = bank;
        this.events = events;
        this.priceRupees = priceRupees;
    }

    private static String shortKey(String key) {
        return key.length() > 8 ? key.substring(0, 8) : key;
    }

    // NOT @Transactional on purpose: the bank is slow (800 ms), and we must not keep a
    // database transaction and connection open while waiting for it. Each database step
    // below is its own short transaction.
    public PaymentResult pay(String number, String user, String idempotencyKey) {

        // 1. Seen this key before? Then give the SAME answer again, and charge nothing.
        var existing = paymentRepository.findByIdempotencyKey(idempotencyKey);
        if (existing.isPresent()) {
            events.publish("DB", "PostgreSQL: key " + shortKey(idempotencyKey) + " found in payments, this is a retry");
            return replay(existing.get(), number, user);
        }
        events.publish("DB", "PostgreSQL: key " + shortKey(idempotencyKey) + " not in payments, new payment");

        // 2. Check the hold BEFORE touching any money (HELD, by this user, not expired).
        seatService.checkHold(number, user);

        // 3. Write the PENDING row first. idempotency_key is UNIQUE, so if a second request
        //    with the same key arrives at the same moment (double-click), only one insert wins.
        Payment payment;
        try {
            payment = paymentRepository.saveAndFlush(new Payment(idempotencyKey, number, user, priceRupees));
        } catch (DataIntegrityViolationException e) {
            throw new PaymentException(Reason.IN_PROGRESS, "Payment already in progress");
        }
        events.publish("DB", "PostgreSQL: INSERT payment (key " + shortKey(idempotencyKey) + ", status PENDING)");
        events.publish("PAY", user + " is paying ₹" + priceRupees + " for " + number);

        // 4. Ask the bank.
        boolean charged = bank.charge(idempotencyKey, user, priceRupees);
        if (!charged) {
            payment.markFailed();
            paymentRepository.save(payment);
            events.publish("DB", "PostgreSQL: UPDATE payment " + shortKey(idempotencyKey) + " to FAILED");
            events.publish("BANK", "Bank declined " + user + "'s card. No money taken (key " + shortKey(idempotencyKey) + ")");
            throw new PaymentException(Reason.DECLINED, "Payment declined. You were not charged.");
        }

        // 5. Money taken -> book the seat. If booking fails now (e.g. the hold ran out while the
        //    bank was slow), give the money back: never keep money for a seat we didn't sell.
        events.publish("BANK", "Bank charged " + user + " ₹" + priceRupees + " (key " + shortKey(idempotencyKey) + ")");
        try {
            seatService.confirm(number, user);
        } catch (RuntimeException e) {
            bank.refund(idempotencyKey, user, priceRupees);
            payment.markRefunded();
            paymentRepository.save(payment);
            events.publish("DB", "PostgreSQL: UPDATE payment " + shortKey(idempotencyKey) + " to REFUNDED");
            events.publish("REFUND", "Paid, but the seat could not be booked (" + e.getMessage()
                    + "). ₹" + priceRupees + " given back to " + user);
            throw new PaymentException(Reason.REFUNDED, e.getMessage() + ". You were refunded.");
        }

        payment.markSucceeded();
        paymentRepository.save(payment);
        events.publish("DB", "PostgreSQL: UPDATE payment " + shortKey(idempotencyKey) + " to SUCCEEDED");
        return PaymentResult.of(payment, false);
    }

    // The key was seen before: answer exactly as the first time did.
    private PaymentResult replay(Payment p, String number, String user) {
        if (!p.getSeatNumber().equals(number) || !p.getUserName().equals(user)) {
            throw new PaymentException(Reason.KEY_REUSED, "Idempotency key already used for another payment");
        }
        if (p.getStatus() == PaymentStatus.SUCCEEDED) {
            events.publish("REPLAY", "Same payment sent again (key " + shortKey(p.getIdempotencyKey())
                    + "). Sent back the saved answer. No second charge.");
        }
        return switch (p.getStatus()) {
            case SUCCEEDED -> PaymentResult.of(p, true);
            case PENDING -> throw new PaymentException(Reason.IN_PROGRESS, "Payment already in progress");
            case FAILED -> throw new PaymentException(Reason.DECLINED, "Payment declined. You were not charged.");
            case REFUNDED -> throw new PaymentException(Reason.REFUNDED, "Payment was refunded");
        };
    }
}
