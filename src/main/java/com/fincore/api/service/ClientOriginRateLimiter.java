
package com.fincore.api.service;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

@Component
public class ClientOriginRateLimiter {

    private static final int MAX_FAILURES = 30;
    private static final Duration WINDOW = Duration.ofMinutes(15);
    private static final int LOCK_COUNT = 256;

    private final ReentrantLock[] locks = createLocks();

    private static ReentrantLock[] createLocks() {
        ReentrantLock[] result = new ReentrantLock[LOCK_COUNT];

        for (int i = 0; i < result.length; i++) {
            result[i] = new ReentrantLock();
        }

        return result;
    }

    private final ConcurrentHashMap<String, AttemptWindow> attempts = new ConcurrentHashMap<>();

    private final Clock clock;

    public ClientOriginRateLimiter() {
        this(Clock.systemUTC());
    }

    ClientOriginRateLimiter(Clock clock) {
        this.clock = clock;
    }

    public boolean isBlocked(String clientAddress) {

        Instant now = clock.instant();
        AtomicBoolean blocked = new AtomicBoolean(false);

        attempts.computeIfPresent(clientAddress, (key, current) -> {

            if (!now.isBefore(current.startedAt().plus(WINDOW))) {
                return null;
            }

            blocked.set(current.count() >= MAX_FAILURES);
            return current;
        });

        return blocked.get();
    }

    public void recordFailure(String clientAddress) {

        Instant now = clock.instant();

        attempts.compute(clientAddress, (key, current) -> {

            if (current == null ||
                    !now.isBefore(current.startedAt().plus(WINDOW))) {

                return new AttemptWindow(1, now);
            }

            return new AttemptWindow(
                    Math.min(MAX_FAILURES, current.count() + 1),
                    current.startedAt());
        });
    }

    public <T> T withClientLock(
            String clientAddress,
            Supplier<T> operation) {

        if (clientAddress == null || clientAddress.isBlank()) {
            throw new IllegalArgumentException(
                    "Client address must not be blank");
        }

        int index = Math.floorMod(
                clientAddress.hashCode(),
                locks.length);

        ReentrantLock lock = locks[index];

        lock.lock();

        try {
            return operation.get();
        } finally {
            lock.unlock();
        }
    }

    @Scheduled(fixedDelay = 300000)
    public void removeExpiredEntries() {

        Instant now = clock.instant();

        attempts.forEach((address, ignored) -> attempts.computeIfPresent(address, (key, current) -> {

            if (!now.isBefore(
                    current.startedAt().plus(WINDOW))) {
                return null;
            }

            return current;
        }));
    }

    public boolean tryRecordFailure(String clientAddress) {

        Instant now = clock.instant();
        AtomicBoolean recorded = new AtomicBoolean(false);

        attempts.compute(clientAddress, (key, current) -> {

            if (current == null ||
                    !now.isBefore(current.startedAt().plus(WINDOW))) {

                recorded.set(true);
                return new AttemptWindow(1, now);
            }

            if (current.count() >= MAX_FAILURES) {
                recorded.set(false);
                return current;
            }

            recorded.set(true);

            return new AttemptWindow(
                    current.count() + 1,
                    current.startedAt());
        });

        return recorded.get();
    }

    private record AttemptWindow(int count, Instant startedAt) {
    }
}
