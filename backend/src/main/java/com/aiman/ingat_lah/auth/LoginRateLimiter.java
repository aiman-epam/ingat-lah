package com.aiman.ingat_lah.auth;

import com.aiman.ingat_lah.common.exception.TooManyRequestsException;
import com.aiman.ingat_lah.user.User;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.ConsumptionProbe;
import io.github.bucket4j.TimeMeter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;

/**
 * Limits login attempts per email, so BCrypt's speed is not the limit on password guessing.
 * <p>
 * One Bucket4j bucket per normalized email, kept in a bounded Caffeine cache. The key is whatever email was sent,
 * whether or not an account exists, so the answer never tells the two apart. In memory and per instance: with more
 * than one replica each has its own count (see {@code docs/decisions.md}).
 * <p>
 * A plain {@code @Component}, not a {@code @Service}, so the logging aspect does not log its calls, and never logs
 * an email or a password.
 */
@Slf4j
@Component
public class LoginRateLimiter {

    /** An entry is never dropped for age before its bucket has refilled, and never sooner than this. */
    static final Duration MIN_EXPIRY = Duration.ofMinutes(15);

    private final LoginRateLimitProperties properties;
    private final TimeMeter timeMeter;
    private final Cache<String, Bucket> buckets;

    @Autowired
    public LoginRateLimiter(LoginRateLimitProperties properties) {
        this(properties, TimeMeter.SYSTEM_MILLISECONDS);
    }

    LoginRateLimiter(LoginRateLimitProperties properties, TimeMeter timeMeter) {
        this.properties = properties;
        this.timeMeter = timeMeter;
        Duration expiry = properties.window().compareTo(MIN_EXPIRY) > 0 ? properties.window() : MIN_EXPIRY;
        this.buckets = Caffeine.newBuilder()
                .maximumSize(properties.maxCacheSize())
                .expireAfterAccess(expiry)
                .build();
    }

    /**
     * Takes one attempt for this email, before the password is checked. Atomic, so parallel guesses cannot go past
     * the limit.
     *
     * @throws TooManyRequestsException when the email has no attempts left
     */
    public void consume(String email) {
        String key = User.normalizeEmail(email);
        ConsumptionProbe probe = buckets.get(key, k -> newBucket()).tryConsumeAndReturnRemaining(1);
        if (!probe.isConsumed()) {
            Duration retryAfter = Duration.ofNanos(probe.getNanosToWaitForRefill());
            log.warn("Login blocked by the rate limit: key {}, retry in {} s", fingerprint(key), retryAfter.toSeconds());
            throw new TooManyRequestsException("Too many login attempts. Try again later", retryAfter);
        }
    }

    /** A successful login gives the email all its attempts back. */
    public void reset(String email) {
        buckets.invalidate(User.normalizeEmail(email));
    }

    long trackedEmails() {
        buckets.cleanUp();
        return buckets.estimatedSize();
    }

    private Bucket newBucket() {
        return Bucket.builder()
                .addLimit(limit -> limit.capacity(properties.attempts())
                        .refillIntervally(properties.attempts(), properties.window()))
                .withCustomTimePrecision(timeMeter)
                .build();
    }

    /** Lets the log show that blocks are for one account, without writing the email to it. */
    private static String fingerprint(String key) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash, 0, 4);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
