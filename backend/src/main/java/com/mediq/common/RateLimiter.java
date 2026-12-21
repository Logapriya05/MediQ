package com.mediq.common;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Fixed-window counters in memory. Enough for one instance; several instances would each keep their own count,
 * so scaling out needs a shared store such as Redis.
 */
@Component
public class RateLimiter {
    private record Window(Instant endsAt, int count) {}

    private final ConcurrentMap<String, Window> windows = new ConcurrentHashMap<>();
    private final boolean enabled;
    private final Clock clock;

    public RateLimiter(MediqProperties props, Clock clock) {
        this.enabled = props.rateLimit().enabled();
        this.clock = clock;
    }

    /** Counts one use of the key and refuses it once the limit is exceeded. */
    public void acquire(String key, int limit, Duration window) {
        if (enabled && count(key, window).count() > limit) throw refused(key);
    }

    /** Refuses when the key already has `limit` recorded uses, without counting this call. */
    public void check(String key, int limit) {
        Window w = windows.get(key);
        if (enabled && w != null && w.endsAt().isAfter(clock.instant()) && w.count() >= limit) throw refused(key);
    }

    public void record(String key, Duration window) {
        if (enabled) count(key, window);
    }

    public void reset(String key) { windows.remove(key); }

    private Window count(String key, Duration window) {
        Instant now = clock.instant();
        // compute() is atomic per key, so parallel requests cannot slip past the limit.
        return windows.compute(key, (k, w) -> w == null || !w.endsAt().isAfter(now)
                ? new Window(now.plus(window), 1) : new Window(w.endsAt(), w.count() + 1));
    }

    private RateLimitException refused(String key) {
        Window w = windows.get(key);
        long seconds = w == null ? 1 : Duration.between(clock.instant(), w.endsAt()).toSeconds() + 1;
        return new RateLimitException(Math.max(1, seconds));
    }

    @Scheduled(fixedDelay = 60_000, initialDelay = 60_000)
    void removeExpired() {
        Instant now = clock.instant();
        windows.values().removeIf(w -> !w.endsAt().isAfter(now));
    }
}
