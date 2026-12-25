package com.seatrush.seatrush;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cache.CacheManager;

// Riya's journey through hold -> confirm / cancel / expiry, one user at a time.
// The hold is only 2 seconds here (instead of 5 minutes) so the expiry test is quick.
// The automatic job is set to run only every 10 minutes, so the tests call
// releaseExpiredHolds() themselves and nothing happens behind their back.
@SpringBootTest(properties = {
        "seatrush.hold-duration=PT2S",
        "seatrush.hold-release-interval-ms=600000"
})
class SeatFlowTest {

    private static final String[] TEST_SEATS = { "J1", "J2", "J3", "J4", "J5" };

    @Autowired
    private SeatService seatService;

    @Autowired
    private SeatRepository seatRepository;

    @Autowired
    private BookingRepository bookingRepository;

    @Autowired
    private CacheManager cacheManager;

    @BeforeEach
    void resetTestSeats() {
        for (String number : TEST_SEATS) {
            bookingRepository.deleteBySeatNumber(number);
            Seat seat = seatRepository.findById(number).orElseThrow();
            seat.release();
            seatRepository.save(seat);
        }
        // The resets above go straight to the repository (no @CacheEvict),
        // so throw the cached seat map away to start every test clean.
        cacheManager.getCache("seats").clear();
    }

    // Step 5: the cached seat map must not lie after a seat changes.
    @Test
    void seatMap_showsAHoldImmediately_despiteTheCache() {
        assertEquals(SeatStatus.AVAILABLE, statusInSeatMap("J1")); // map is now cached

        seatService.hold("J1", "riya"); // @CacheEvict must throw the old map away

        assertEquals(SeatStatus.HELD, statusInSeatMap("J1"));
    }

    private SeatStatus statusInSeatMap(String number) {
        return seatService.getAllSeats().stream()
                .filter(seat -> seat.getNumber().equals(number))
                .findFirst().orElseThrow()
                .getStatus();
    }

    @Test
    void holdThenConfirm_booksTheSeat() {
        Seat held = seatService.hold("J1", "riya");
        assertEquals(SeatStatus.HELD, held.getStatus());
        assertEquals("riya", held.getHeldBy());

        Seat booked = seatService.confirm("J1", "riya");
        assertEquals(SeatStatus.BOOKED, booked.getStatus());
        assertEquals("riya", booked.getBookedBy());
        assertTrue(bookingRepository.existsBySeatNumber("J1"));
    }

    @Test
    void heldSeat_cannotBeHeldBySomeoneElse() {
        seatService.hold("J2", "riya");

        SeatException e = assertThrows(SeatException.class, () -> seatService.hold("J2", "aman"));
        assertEquals(SeatException.Reason.NOT_AVAILABLE, e.getReason());
    }

    @Test
    void onlyTheHolder_canConfirm() {
        seatService.hold("J3", "riya");

        SeatException e = assertThrows(SeatException.class, () -> seatService.confirm("J3", "aman"));
        assertEquals(SeatException.Reason.NOT_YOUR_HOLD, e.getReason());
        assertFalse(bookingRepository.existsBySeatNumber("J3"));
    }

    @Test
    void cancel_makesTheSeatAvailableAgain() {
        seatService.hold("J4", "riya");

        Seat seat = seatService.cancel("J4", "riya");
        assertEquals(SeatStatus.AVAILABLE, seat.getStatus());

        // Someone else can now hold it.
        assertEquals("aman", seatService.hold("J4", "aman").getHeldBy());
    }

    @Test
    void expiredHold_cannotBeConfirmed_andIsReleased() throws InterruptedException {
        seatService.hold("J5", "riya");

        Thread.sleep(2500); // wait longer than the 2-second hold

        SeatException e = assertThrows(SeatException.class, () -> seatService.confirm("J5", "riya"));
        assertEquals(SeatException.Reason.HOLD_EXPIRED, e.getReason());

        int released = seatService.releaseExpiredHolds();
        assertTrue(released >= 1);
        assertEquals(SeatStatus.AVAILABLE, seatRepository.findById("J5").orElseThrow().getStatus());
    }
}
