package com.seatrush.seatrush;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Version;
import java.io.Serializable;

@Entity
public class Seat implements Serializable {

    @Id
    private String number;

    // Stored as text ("AVAILABLE", "HELD", "BOOKED"), not as 0/1/2,
    // so the table is readable and reordering the enum can't break old rows.
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private SeatStatus status;

    private String heldBy;          // who is holding it (only while HELD)

    private Instant holdExpiresAt;  // when the hold runs out (only while HELD)

    private String bookedBy;        // who booked it (only when BOOKED)

    // Optimistic lock "sticker": Hibernate adds "and version = ?" to every UPDATE
    // and increases it by 1 on each save. No getter, so it stays out of the JSON.
    @Version
    private Long version;

    protected Seat() {
    }

    public Seat(String number) {
        this.number = number;
        this.status = SeatStatus.AVAILABLE;
    }

    public String getNumber() {
        return number;
    }

    public SeatStatus getStatus() {
        return status;
    }

    public String getHeldBy() {
        return heldBy;
    }

    public Instant getHoldExpiresAt() {
        return holdExpiresAt;
    }

    public String getBookedBy() {
        return bookedBy;
    }

    // --- State changes. The SERVICE decides whether a change is allowed;
    // --- these methods only change the fields together, so they never get out of step.

    // AVAILABLE -> HELD
    public void hold(String user, Instant expiresAt) {
        this.status = SeatStatus.HELD;
        this.heldBy = user;
        this.holdExpiresAt = expiresAt;
    }

    // HELD -> BOOKED
    public void book(String user) {
        this.status = SeatStatus.BOOKED;
        this.bookedBy = user;
        this.heldBy = null;
        this.holdExpiresAt = null;
    }

    // anything -> AVAILABLE (cancel, expiry, and test resets)
    public void release() {
        this.status = SeatStatus.AVAILABLE;
        this.heldBy = null;
        this.holdExpiresAt = null;
        this.bookedBy = null;
    }
}
