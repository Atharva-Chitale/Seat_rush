package com.seatrush.seatrush;

import org.springframework.boot.cache.autoconfigure.RedisCacheManagerBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.cache.RedisCacheWriter;
import org.springframework.data.redis.connection.RedisConnectionFactory;

// Make cache writes and deletes happen IMMEDIATELY.
//
// By default (Spring Data Redis 4.2.1, checked in its code) @CacheEvict sends the
// DELETE to Redis in the background and does not wait for it. So right after a hold,
// the next read could still find the old seat map for a moment. Our test
// SeatFlowTest.seatMap_showsAHoldImmediately_despiteTheCache caught this (failed 1 of 4 runs).
// immediateWrites() makes Spring wait until Redis has really deleted the note.
@Configuration
public class CacheConfig {

    @Bean
    RedisCacheManagerBuilderCustomizer immediateCacheWrites(RedisConnectionFactory connectionFactory) {
        return builder -> builder.cacheWriter(
                RedisCacheWriter.create(connectionFactory, writer -> writer.immediateWrites()));
    }
}
