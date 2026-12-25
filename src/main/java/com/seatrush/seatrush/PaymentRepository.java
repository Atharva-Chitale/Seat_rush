package com.seatrush.seatrush;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.annotation.Transactional;

public interface PaymentRepository extends JpaRepository<Payment, Long> {

    // "Have we seen this ticket number before?"
    Optional<Payment> findByIdempotencyKey(String idempotencyKey);

    // Used by tests to start clean.
    @Transactional
    void deleteBySeatNumber(String seatNumber);
}
