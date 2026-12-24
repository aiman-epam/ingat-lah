package com.aiman.ingat_lah.auth;

import com.aiman.ingat_lah.common.exception.TooManyRequestsException;
import io.github.bucket4j.TimeMeter;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LoginRateLimiterTest {

    private final AtomicLong nanos = new AtomicLong();
    private final TimeMeter clock = new TimeMeter() {
        @Override
        public long currentTimeNanos() {
            return nanos.get();
        }

        @Override
        public boolean isWallClockBased() {
            return false;
        }
    };

    private LoginRateLimiter limiter(long maxCacheSize) {
        return new LoginRateLimiter(new LoginRateLimitProperties(5, 60, Duration.ofMinutes(15), maxCacheSize), clock);
    }

    @Test
    void sixthAttemptInTheWindow_isRefused_withTheTimeLeft() {
        LoginRateLimiter limiter = limiter(100);
        for (int i = 0; i < 5; i++) {
            limiter.consume("aiman@example.com");
        }
        nanos.addAndGet(Duration.ofMinutes(10).toNanos());

        assertThatThrownBy(() -> limiter.consume("aiman@example.com"))
                .isInstanceOfSatisfying(TooManyRequestsException.class, e ->
                        assertThat(e.getRetryAfter()).isEqualTo(Duration.ofMinutes(5)));
    }

    @Test
    void afterTheWindow_allFiveAttemptsComeBackAtOnce_notOneByOne() {
        LoginRateLimiter limiter = limiter(100);
        for (int i = 0; i < 5; i++) {
            limiter.consume("aiman@example.com");
        }
        nanos.addAndGet(Duration.ofMinutes(14).toNanos());
        assertThatThrownBy(() -> limiter.consume("aiman@example.com")).isInstanceOf(TooManyRequestsException.class);

        nanos.addAndGet(Duration.ofMinutes(1).toNanos());

        assertThatCode(() -> {
            for (int i = 0; i < 5; i++) {
                limiter.consume("aiman@example.com");
            }
        }).doesNotThrowAnyException();
        assertThatThrownBy(() -> limiter.consume("aiman@example.com")).isInstanceOf(TooManyRequestsException.class);
    }

    @Test
    void reset_givesTheAttemptsBack() {
        LoginRateLimiter limiter = limiter(100);
        for (int i = 0; i < 5; i++) {
            limiter.consume("aiman@example.com");
        }

        limiter.reset(" Aiman@Example.com ");

        assertThatCode(() -> limiter.consume("aiman@example.com")).doesNotThrowAnyException();
    }

    @Test
    void theCacheIsBounded() {
        LoginRateLimiter limiter = limiter(50);
        for (int i = 0; i < 5_000; i++) {
            limiter.consume("user" + i + "@example.com");
        }

        assertThat(limiter.trackedEmails()).isLessThanOrEqualTo(50);
    }
}
