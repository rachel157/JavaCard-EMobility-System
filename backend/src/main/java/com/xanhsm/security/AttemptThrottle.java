package com.xanhsm.security;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Bộ đếm thất bại liên tiếp dùng chung (in-memory): sau {@code maxFailures} lần sai LIÊN TIẾP theo một khóa
 * -> khóa đó bị tạm khóa {@code lockDuration}, mọi yêu cầu trả HTTP 429 (kể cả khi lần sau nhập đúng).
 * Đồng hồ có thể thay thế trong kiểm thử ({@link #useClock(Clock)}).
 * Dùng bởi {@link LoginThrottleService} (B1-3) và {@link PukUnblockThrottleService} (R2-1).
 */
public abstract class AttemptThrottle {

    private static final class Entry {
        int failures;
        Instant lockedUntil;
    }

    private final ConcurrentHashMap<String, Entry> entries = new ConcurrentHashMap<>();
    private final int maxFailures;
    private final Duration lockDuration;
    private final String lockedMessagePrefix;
    private volatile Clock clock = Clock.systemUTC();

    protected AttemptThrottle(int maxFailures, Duration lockDuration, String lockedMessagePrefix) {
        this.maxFailures = Math.max(1, maxFailures);
        this.lockDuration = lockDuration;
        this.lockedMessagePrefix = lockedMessagePrefix;
    }

    public void useClock(Clock clock) {
        this.clock = clock != null ? clock : Clock.systemUTC();
    }

    public void resetAll() {
        entries.clear();
    }

    public int getMaxFailures() {
        return maxFailures;
    }

    public Duration getLockDuration() {
        return lockDuration;
    }

    /** true nếu khóa đang bị tạm khóa (không ném lỗi). */
    public boolean isLocked(String key) {
        Entry e = entries.get(key);
        if (e == null) {
            return false;
        }
        synchronized (e) {
            return e.lockedUntil != null && clock.instant().isBefore(e.lockedUntil);
        }
    }

    /** Ném 429 nếu một trong các khóa đang bị tạm khóa. */
    public void assertNotLocked(String... keys) {
        Instant now = clock.instant();
        for (String key : keys) {
            Entry e = entries.get(key);
            if (e == null) {
                continue;
            }
            synchronized (e) {
                if (e.lockedUntil != null) {
                    if (now.isBefore(e.lockedUntil)) {
                        long secs = Math.max(1, Duration.between(now, e.lockedUntil).getSeconds());
                        long mins = (secs + 59) / 60;
                        throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                                lockedMessagePrefix + mins + " phút.");
                    }
                    e.lockedUntil = null;
                    e.failures = 0;
                }
            }
        }
    }

    /** Ghi nhận 1 lần thất bại; trả về true nếu lần này làm (ít nhất một) khóa bị tạm khóa. */
    public boolean recordFailure(String... keys) {
        Instant now = clock.instant();
        boolean locked = false;
        for (String key : keys) {
            Entry e = entries.computeIfAbsent(key, k -> new Entry());
            synchronized (e) {
                if (e.lockedUntil != null && !now.isBefore(e.lockedUntil)) {
                    e.lockedUntil = null;
                    e.failures = 0;
                }
                e.failures++;
                if (e.failures >= maxFailures) {
                    e.lockedUntil = now.plus(lockDuration);
                    locked = true;
                }
            }
        }
        return locked;
    }

    public void recordSuccess(String... keys) {
        for (String key : keys) {
            entries.remove(key);
        }
    }
}
