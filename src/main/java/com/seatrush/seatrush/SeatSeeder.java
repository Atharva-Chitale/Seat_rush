package com.seatrush.seatrush;

import java.util.ArrayList;
import java.util.List;

import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

@Component
public class SeatSeeder implements CommandLineRunner {

    private final SeatRepository seatRepository;

    public SeatSeeder(SeatRepository seatRepository) {
        this.seatRepository = seatRepository;
    }

    @Override
    public void run(String... args) {
        if (seatRepository.count() > 0) {
            return;
        }

        List<Seat> seats = new ArrayList<>();
        for (char row = 'A'; row <= 'J'; row++) {
            for (int number = 1; number <= 12; number++) {
                seats.add(new Seat(String.valueOf(row) + number));
            }
        }

        seatRepository.saveAll(seats);
    }
}