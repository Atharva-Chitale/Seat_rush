package com.seatrush.seatrush;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.annotation.Transactional;

public interface BookingRepository extends JpaRepository<Booking, Long> {

    boolean existsBySeatNumber(String seatNumber);

    // A delete needs a transaction; this sticker gives it one.
    @Transactional
    void deleteBySeatNumber(String seatNumber);
}
