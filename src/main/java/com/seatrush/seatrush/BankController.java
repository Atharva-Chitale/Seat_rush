package com.seatrush.seatrush;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

// The "bank control" for demos: see the fake bank's statement, and choose how it behaves
// (always works / random failures / always fails, and how slow it is).
@RestController
@RequestMapping("/bank")
public class BankController {

    public record BankStatus(double failureRate, long delayMs, List<FakePaymentGateway.LedgerEntry> ledger) {
    }

    private final FakePaymentGateway bank;

    public BankController(FakePaymentGateway bank) {
        this.bank = bank;
    }

    @GetMapping
    public BankStatus status() {
        return new BankStatus(bank.getFailureRate(), bank.getDelayMs(), bank.getLedger());
    }

    // e.g. POST /bank/settings?failureRate=1.0        -> every payment fails
    //      POST /bank/settings?failureRate=0&delayMs=0 -> instant, always works
    @PostMapping("/settings")
    public BankStatus settings(@RequestParam(required = false) Double failureRate,
                               @RequestParam(required = false) Long delayMs) {
        if (failureRate != null) {
            bank.setFailureRate(failureRate);
        }
        if (delayMs != null) {
            bank.setDelayMs(delayMs);
        }
        return status();
    }
}
