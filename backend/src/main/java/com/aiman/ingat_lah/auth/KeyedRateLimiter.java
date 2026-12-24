package com.aiman.ingat_lah.auth;

import com.aiman.ingat_lah.common.exception.TooManyRequestsException;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.ConsumptionProbe;
import io.github.bucket4j.TimeMeter;
import lombok.extern.slf4j.Slf4j;

import java.time.Duration;
import java.util.function.UnaryOperator;

/**
 * One Bucket4j bucket per key, in a bounded Caffeine cache: {@code attempts} per {@code window}, and all of them come
 * back together when the window ends. In memory and per instance (see {@code docs/decisions.md}).
 * <p>
 * A blocked key is logged once per window, not once per request, so a flood does not become a flood of log lines.
 * The caller says how a key is shown in the log, so an email is never written to it.
 */
@Slf4j
class KeyedRateLimiter {

    /** An entry is never dropped for age before its bucket has refilled, and never sooner than this. */
    static final Duration MIN_EXPIRY = Duration.ofMinutes(15);

    private final String name;
    private final int attempts;
    private final Duration window;
    private final TimeMeter timeMeter;
    private final UnaryOperator<String> logKey;
    private final Cache<String, Bucket> buckets;
    /** Keys already logged in this window. An entry ends with the window, so the next window logs again. */
    private final Cache<String, Boolean> logged;

    KeyedRateLimiter(String name, int attempts, Duration window, long maxCacheSize, TimeMeter timeMeter,
                     UnaryOperator<String> logKey) {
        this.name = name;
        this.attempts = attempts;
        this.window = window;
        this.timeMeter = timeMeter;
        this.logKey = logKey;
        Duration expiry = window.compareTo(MIN_EXPIRY) > 0 ? window : MIN_EXPIRY;
        this.buckets = Caffeine.newBuilder()
                .maximumSize(maxCacheSize)
                .expireAfterAccess(expiry)
                .ticker(timeMeter::currentTimeNanos)
                .build();
        this.logged = Caffeine.newBuilder()
                .maximumSize(maxCacheSize)
                .expireAfterWrite(window)
                .ticker(timeMeter::currentTimeNanos)
                .build();
    }

    /**
     * Takes one attempt for the key. Atomic, so parallel requests cannot go past the limit.
     *
     * @throws TooManyRequestsException when the key has no attempts left
     */
    void consume(String key) {
        ConsumptionProbe probe = buckets.get(key, k -> newBucket()).tryConsumeAndReturnRemaining(1);
        if (!probe.isConsumed()) {
            Duration retryAfter = Duration.ofNanos(probe.getNanosToWaitForRefill());
            if (logged.asMap().putIfAbsent(key, Boolean.TRUE) == null) {
                log.warn("Rate limit hit ({}): key {}, retry in {} s. Later blocks in this window are not logged",
                        name, logKey.apply(key), retryAfter.toSeconds());
            }
            throw new TooManyRequestsException("Too many attempts, try again later", retryAfter);
        }
    }

    /**
     * Gives the key one attempt back, never above the limit. Does nothing for a key that is not tracked, because its
     * bucket is full already.
     */
    void refund(String key) {
        Bucket bucket = buckets.getIfPresent(key);
        if (bucket != null) {
            bucket.addTokens(1);
        }
    }

    /** Gives the key all its attempts back. */
    void reset(String key) {
        buckets.invalidate(key);
        logged.invalidate(key);
    }

    long trackedKeys() {
        buckets.cleanUp();
        return buckets.estimatedSize();
    }

    private Bucket newBucket() {
        return Bucket.builder()
                .addLimit(limit -> limit.capacity(attempts).refillIntervally(attempts, window))
                .withCustomTimePrecision(timeMeter)
                .build();
    }
}
