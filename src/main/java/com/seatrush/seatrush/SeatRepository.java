package com.seatrush.seatrush;

import java.time.Instant;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;

public interface SeatRepository extends JpaRepository<Seat, String> {

    // Pessimistic lock: "SELECT ... FOR UPDATE". Others wanting this row wait.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM Seat s WHERE s.number = :number")
    Optional<Seat> findByNumberForUpdate(@Param("number") String number);

    // Release every hold that ran out, in ONE update statement.
    // It also bumps the version, so a confirm that read the seat earlier will fail
    // its optimistic check instead of booking an expired hold.
    @Modifying(clearAutomatically = true)
    @Query("""
            UPDATE Seat s
               SET s.status = :available, s.heldBy = null, s.holdExpiresAt = null,
                   s.version = s.version + 1
             WHERE s.status = :held AND s.holdExpiresAt < :now
            """)
    int releaseHoldsExpiredBefore(@Param("now") Instant now,
                                  @Param("held") SeatStatus held,
                                  @Param("available") SeatStatus available);

    // Demo reset: every seat back to AVAILABLE in one statement.
    // Bumps the version so anyone still holding an old copy fails their optimistic check.
    @Modifying(clearAutomatically = true)
    @Query("""
            UPDATE Seat s
               SET s.status = :available, s.heldBy = null, s.holdExpiresAt = null,
                   s.bookedBy = null, s.version = s.version + 1
            """)
    int resetAll(@Param("available") SeatStatus available);

    // NO-LOCK demo only: a plain UPDATE that does NOT check or bump the version.
    // Used by SeatService.holdWithoutLock to show the double-booking bug on purpose.
    @Modifying
    @Query("""
            UPDATE Seat s
               SET s.status = :held, s.heldBy = :user, s.holdExpiresAt = :expiresAt
             WHERE s.number = :number
            """)
    int forceHold(@Param("number") String number,
                  @Param("user") String user,
                  @Param("expiresAt") Instant expiresAt,
                  @Param("held") SeatStatus held);
}
