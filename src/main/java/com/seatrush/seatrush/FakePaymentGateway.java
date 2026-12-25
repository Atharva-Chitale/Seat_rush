package com.seatrush.seatrush;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ThreadLocalRandom;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

// A pretend bank. It is slow on purpose and sometimes says "declined" on purpose,
// so we can watch retries and double-clicks. It keeps its own statement (ledger)
// so tests and the UI can check: "how many times was this person REALLY charged?"
@Component
public class FakePaymentGateway {

    // One line on the bank statement.
    public record LedgerEntry(String type, String idempotencyKey, String user, long amountRupees, Instant at) {
    }

    // volatile: changed from the UI while other threads read it, and every thread
    // must see the newest value at once.
    private volatile double failureRate;
    private volatile long delayMs;

    // Safe when many threads add at the same time (a normal ArrayList is not).
    private final List<LedgerEntry> ledger = new CopyOnWriteArrayList<>();

    public FakePaymentGateway(@Value("${seatrush.payment.failure-rate:0.3}") double failureRate,
                              @Value("${seatrush.payment.delay-ms:800}") long delayMs) {
        this.failureRate = failureRate;
        this.delayMs = delayMs;
    }

    // Try to take the money. true = charged, false = declined (nothing taken).
    public boolean charge(String idempotencyKey, String user, long amountRupees) {
        sleep(delayMs); // the bank is slow

        if (ThreadLocalRandom.current().nextDouble() < failureRate) {
            return false; // the dice said "declined"
        }
        ledger.add(new LedgerEntry("CHARGE", idempotencyKey, user, amountRupees, Instant.now()));
        return true;
    }

    // Give the money back.
    public void refund(String idempotencyKey, String user, long amountRupees) {
        ledger.add(new LedgerEntry("REFUND", idempotencyKey, user, amountRupees, Instant.now()));
    }

    // How many times was money really taken for this key? Must never be more than 1.
    public long chargeCountFor(String idempotencyKey) {
        return ledger.stream()
                .filter(e -> e.type().equals("CHARGE") && e.idempotencyKey().equals(idempotencyKey))
                .count();
    }

    public List<LedgerEntry> getLedger() {
        return List.copyOf(ledger);
    }

    // Demo reset: start with an empty statement.
    public void clearLedger() {
        ledger.clear();
    }

    public double getFailureRate() { return failureRate; }
    public long getDelayMs() { return delayMs; }

    // The "bank control" in the UI and the tests use these.
    public void setFailureRate(double failureRate) {
        if (failureRate < 0 || failureRate > 1) {
            throw new IllegalArgumentException("failureRate must be between 0 and 1");
        }
        this.failureRate = failureRate;
    }

    public void setDelayMs(long delayMs) {
        if (delayMs < 0 || delayMs > 10_000) {
            throw new IllegalArgumentException("delayMs must be between 0 and 10000");
        }
        this.delayMs = delayMs;
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
