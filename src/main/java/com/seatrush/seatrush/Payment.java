package com.seatrush.seatrush;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;

// One row per payment ATTEMPT, identified by the client's idempotency key.
// idempotency_key is UNIQUE: the database itself refuses a second row with the same key,
// so two identical requests can never both start a charge.
@Entity
public class Payment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private String idempotencyKey;

    @Column(nullable = false)
    private String seatNumber;

    @Column(nullable = false)
    private String userName;

    // Money is never a double (0.1 + 0.2 != 0.3 in floating point). Whole rupees are exact.
    @Column(nullable = false)
    private long amountRupees;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private PaymentStatus status;

    @Column(nullable = false)
    private Instant createdAt;

    protected Payment() {
    }

    public Payment(String idempotencyKey, String seatNumber, String userName, long amountRupees) {
        this.idempotencyKey = idempotencyKey;
        this.seatNumber = seatNumber;
        this.userName = userName;
        this.amountRupees = amountRupees;
        this.status = PaymentStatus.PENDING;
        this.createdAt = Instant.now();
    }

    public void markSucceeded() {
        this.status = PaymentStatus.SUCCEEDED;
    }

    public void markFailed() {
        this.status = PaymentStatus.FAILED;
    }

    public void markRefunded() {
        this.status = PaymentStatus.REFUNDED;
    }

    public Long getId() { return id; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public String getSeatNumber() { return seatNumber; }
    public String getUserName() { return userName; }
    public long getAmountRupees() { return amountRupees; }
    public PaymentStatus getStatus() { return status; }
    public Instant getCreatedAt() { return createdAt; }
}
