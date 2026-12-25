package com.seatrush.seatrush;

// The three states a seat can be in.
// AVAILABLE -> HELD     when someone selects it (hold)
// HELD      -> BOOKED   when the holder pays (confirm)
// HELD      -> AVAILABLE when the holder cancels, or the hold expires
public enum SeatStatus {
    AVAILABLE,
    HELD,
    BOOKED
}
