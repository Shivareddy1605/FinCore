
package com.fincore.api.service;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class ClientOriginRateLimiterTests {

    @Test
    void blocksAfterThirtyFailures() {

        ClientOriginRateLimiter limiter =
                new ClientOriginRateLimiter();

        String address = "192.0.2.10";

        for (int i = 0; i < 29; i++) {
            limiter.recordFailure(address);
            assertFalse(limiter.isBlocked(address));
        }

        limiter.recordFailure(address);

        assertTrue(limiter.isBlocked(address));
    }

    @Test
    void differentClientAddressesHaveIndependentLimits() {

        ClientOriginRateLimiter limiter =
                new ClientOriginRateLimiter();

        String first = "192.0.2.10";
        String second = "192.0.2.20";

        for (int i = 0; i < 30; i++) {
            limiter.recordFailure(first);
        }

        assertTrue(limiter.isBlocked(first));
        assertFalse(limiter.isBlocked(second));
    }

    @Test
    void limitExpiresAfterFifteenMinutes() {

        Instant start =
                Instant.parse("2026-01-01T10:00:00Z");

        AtomicReference<Instant> currentTime =
                new AtomicReference<>(start);

        Clock clock = new Clock() {

            @Override
            public Instant instant() {
                return currentTime.get();
            }

            @Override
            public ZoneId getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(ZoneId zone) {
                return this;
            }
        };

        ClientOriginRateLimiter limiter =
                new ClientOriginRateLimiter(clock);

        String address = "192.0.2.10";

        for (int i = 0; i < 30; i++) {
            limiter.recordFailure(address);
        }

        assertTrue(limiter.isBlocked(address));

        currentTime.set(
                start.plus(Duration.ofMinutes(15))
        );

        assertFalse(limiter.isBlocked(address));
    }

@Test
void tryRecordFailureStopsAtThirty() {

    ClientOriginRateLimiter limiter =
            new ClientOriginRateLimiter();

    String address = "192.0.2.10";

    for (int i = 0; i < 30; i++) {
        assertTrue(limiter.tryRecordFailure(address));
    }

    assertFalse(limiter.tryRecordFailure(address));
    assertTrue(limiter.isBlocked(address));
}

@Test
void concurrentFailuresCannotExceedThirty() throws Exception {

    ClientOriginRateLimiter limiter =
            new ClientOriginRateLimiter();

    java.util.concurrent.ExecutorService executor =
            java.util.concurrent.Executors.newFixedThreadPool(40);

    java.util.concurrent.CountDownLatch ready =
            new java.util.concurrent.CountDownLatch(40);

    java.util.concurrent.CountDownLatch start =
            new java.util.concurrent.CountDownLatch(1);

    try {
        java.util.List<java.util.concurrent.Future<Boolean>> results =
                new java.util.ArrayList<>();

        for (int i = 0; i < 40; i++) {
            results.add(executor.submit(() -> {
                ready.countDown();
                start.await();

                return limiter.tryRecordFailure("192.0.2.10");
            }));
        }

        assertTrue(ready.await(
                5, java.util.concurrent.TimeUnit.SECONDS));

        start.countDown();

        int recorded = 0;

        for (java.util.concurrent.Future<Boolean> result : results) {
            if (result.get(
                    5, java.util.concurrent.TimeUnit.SECONDS)) {
                recorded++;
            }
        }

        assertEquals(30, recorded);

    } finally {
        start.countDown();
        executor.shutdownNow();
    }
}

}
