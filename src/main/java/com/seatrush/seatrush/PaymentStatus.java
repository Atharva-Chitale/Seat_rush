package com.seatrush.seatrush;

// Where a payment attempt is:
// PENDING   = we started it and are talking to the bank right now
// SUCCEEDED = the bank charged the money and the seat is booked
// FAILED    = the bank said no; no money was taken
// REFUNDED  = the bank charged, but the seat could not be booked (e.g. the hold ran out
//             while the bank was slow), so the money was given back
public enum PaymentStatus {
    PENDING,
    SUCCEEDED,
    FAILED,
    REFUNDED
}
