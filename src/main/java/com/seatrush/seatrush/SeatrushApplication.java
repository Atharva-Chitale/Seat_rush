package com.seatrush.seatrush;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.cache.annotation.EnableCaching;

@SpringBootApplication
@EnableScheduling // switches on @Scheduled methods (HoldExpiryJob)
@EnableCaching    // switches on @Cacheable / @CacheEvict

public class SeatrushApplication {
	public static void main(String[] args) {
		SpringApplication.run(SeatrushApplication.class, args);
	}

}
