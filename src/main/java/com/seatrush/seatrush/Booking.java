package com.seatrush.seatrush;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;

// The database safety net.
// Every confirmed booking adds one row here. seat_number is UNIQUE, so PostgreSQL
// itself refuses a second booking for the same seat, even if the Java code has a bug.
@Entity
public class Booking {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private String seatNumber;

    // "user" is a reserved word in PostgreSQL, so the column is called user_name.
    @Column(nullable = false)
    private String userName;

    @Column(nullable = false)
    private Instant bookedAt;

    protected Booking() {
    }

    public Booking(String seatNumber, String userName, Instant bookedAt) {
        this.seatNumber = seatNumber;
        this.userName = userName;
        this.bookedAt = bookedAt;
    }

    public Long getId() {
        return id;
    }

    public String getSeatNumber() {
        return seatNumber;
    }

    public String getUserName() {
        return userName;
    }

    public Instant getBookedAt() {
        return bookedAt;
    }
}
