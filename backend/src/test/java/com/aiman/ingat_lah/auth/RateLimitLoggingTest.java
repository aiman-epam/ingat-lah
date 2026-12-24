package com.aiman.ingat_lah.auth;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.aiman.ingat_lah.auth.AddressRateLimiter.Endpoint;
import com.aiman.ingat_lah.common.exception.TooManyRequestsException;
import io.github.bucket4j.TimeMeter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

/** A blocked key is logged once per window, and the log never holds an email. */
class RateLimitLoggingTest {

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
    private final LoginRateLimitProperties properties =
            new LoginRateLimitProperties(2, 3, Duration.ofMinutes(15), 100);

    private final Logger logger = (Logger) LoggerFactory.getLogger(KeyedRateLimiter.class);
    private ListAppender<ILoggingEvent> appender;

    @BeforeEach
    void attachAppender() {
        appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        logger.setLevel(Level.INFO);
    }

    @AfterEach
    void detachAppender() {
        logger.detachAppender(appender);
    }

    private void block(Runnable attempt) {
        try {
            attempt.run();
        } catch (TooManyRequestsException expected) {
            // the limiter says no: that is what is counted
        }
    }

    private List<String> messages() {
        return appender.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
    }

    @Test
    void anAddressBlockedTenTimes_isLoggedOnce_andAgainInTheNextWindow() {
        AddressRateLimiter limiter = new AddressRateLimiter(properties, clock);
        for (int i = 0; i < 13; i++) {
            block(() -> limiter.consume(Endpoint.LOGIN, "203.0.113.7"));
        }

        assertThat(messages()).hasSize(1);
        assertThat(messages().get(0)).contains("203.0.113.7");

        nanos.addAndGet(Duration.ofMinutes(15).toNanos());
        for (int i = 0; i < 13; i++) {
            block(() -> limiter.consume(Endpoint.LOGIN, "203.0.113.7"));
        }

        assertThat(messages()).hasSize(2);
    }

    @Test
    void eachBlockedAddress_isLoggedOnce() {
        AddressRateLimiter limiter = new AddressRateLimiter(properties, clock);
        for (String address : List.of("203.0.113.7", "203.0.113.8")) {
            for (int i = 0; i < 6; i++) {
                block(() -> limiter.consume(Endpoint.LOGIN, address));
            }
        }

        assertThat(messages()).hasSize(2);
    }

    @Test
    void anEmailBlockedManyTimes_isLoggedOnce_withoutTheEmail() {
        LoginRateLimiter limiter = new LoginRateLimiter(properties, clock);
        for (int i = 0; i < 10; i++) {
            block(() -> limiter.consume("Aiman@Example.com"));
        }

        assertThat(messages()).hasSize(1);
        assertThat(messages().get(0)).doesNotContainIgnoringCase("aiman").doesNotContain("example.com");
    }

    @Test
    void aSuccessfulLogin_startsTheLoggingOverForThatEmail() {
        LoginRateLimiter limiter = new LoginRateLimiter(properties, clock);
        for (int i = 0; i < 4; i++) {
            block(() -> limiter.consume("aiman@example.com"));
        }
        limiter.reset("aiman@example.com");
        for (int i = 0; i < 4; i++) {
            block(() -> limiter.consume("aiman@example.com"));
        }

        assertThat(messages()).hasSize(2);
    }
}
