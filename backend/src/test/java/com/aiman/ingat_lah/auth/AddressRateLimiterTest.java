package com.aiman.ingat_lah.auth;

import com.aiman.ingat_lah.auth.AddressRateLimiter.Endpoint;
import com.aiman.ingat_lah.common.exception.TooManyRequestsException;
import io.github.bucket4j.TimeMeter;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AddressRateLimiterTest {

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

    private AddressRateLimiter limiter(int ipAttempts, long maxCacheSize) {
        return new AddressRateLimiter(
                new LoginRateLimitProperties(5, ipAttempts, Duration.ofMinutes(15), maxCacheSize), clock);
    }

    @Test
    void theAttemptAfterTheLimit_isRefused_withTheTimeLeft() {
        AddressRateLimiter limiter = limiter(60, 100);
        for (int i = 0; i < 60; i++) {
            limiter.consume(Endpoint.LOGIN, "203.0.113.7");
        }
        nanos.addAndGet(Duration.ofMinutes(10).toNanos());

        assertThatThrownBy(() -> limiter.consume(Endpoint.LOGIN, "203.0.113.7"))
                .isInstanceOfSatisfying(TooManyRequestsException.class, e -> {
                    assertThat(e.getMessage()).isEqualTo("Too many attempts, try again later");
                    assertThat(e.getRetryAfter()).isEqualTo(Duration.ofMinutes(5));
                });
    }

    @Test
    void anotherAddress_isNotAffected() {
        AddressRateLimiter limiter = limiter(3, 100);
        for (int i = 0; i < 3; i++) {
            limiter.consume(Endpoint.LOGIN, "203.0.113.7");
        }

        assertThatCode(() -> limiter.consume(Endpoint.LOGIN, "203.0.113.8")).doesNotThrowAnyException();
    }

    @Test
    void loginAndRegister_areCountedApart() {
        AddressRateLimiter limiter = limiter(3, 100);
        for (int i = 0; i < 3; i++) {
            limiter.consume(Endpoint.REGISTER, "203.0.113.7");
        }

        assertThatThrownBy(() -> limiter.consume(Endpoint.REGISTER, "203.0.113.7"))
                .isInstanceOf(TooManyRequestsException.class);
        assertThatCode(() -> limiter.consume(Endpoint.LOGIN, "203.0.113.7")).doesNotThrowAnyException();
    }

    @Test
    void afterTheWindow_allTheAttemptsComeBack() {
        AddressRateLimiter limiter = limiter(3, 100);
        for (int i = 0; i < 3; i++) {
            limiter.consume(Endpoint.LOGIN, "203.0.113.7");
        }
        nanos.addAndGet(Duration.ofMinutes(15).toNanos());

        assertThatCode(() -> {
            for (int i = 0; i < 3; i++) {
                limiter.consume(Endpoint.LOGIN, "203.0.113.7");
            }
        }).doesNotThrowAnyException();
    }

    @Test
    void refund_givesBackOneAttempt_notAll() {
        AddressRateLimiter limiter = limiter(3, 100);
        for (int i = 0; i < 3; i++) {
            limiter.consume(Endpoint.LOGIN, "203.0.113.7");
        }

        limiter.refund(Endpoint.LOGIN, "203.0.113.7");

        assertThatCode(() -> limiter.consume(Endpoint.LOGIN, "203.0.113.7")).doesNotThrowAnyException();
        assertThatThrownBy(() -> limiter.consume(Endpoint.LOGIN, "203.0.113.7"))
                .isInstanceOf(TooManyRequestsException.class);
    }

    @Test
    void refund_neverGoesAboveTheLimit() {
        AddressRateLimiter limiter = limiter(3, 100);
        limiter.consume(Endpoint.LOGIN, "203.0.113.7");

        for (int i = 0; i < 10; i++) {
            limiter.refund(Endpoint.LOGIN, "203.0.113.7");
        }

        assertThatCode(() -> {
            for (int i = 0; i < 3; i++) {
                limiter.consume(Endpoint.LOGIN, "203.0.113.7");
            }
        }).doesNotThrowAnyException();
        assertThatThrownBy(() -> limiter.consume(Endpoint.LOGIN, "203.0.113.7"))
                .isInstanceOf(TooManyRequestsException.class);
    }

    @Test
    void refund_ofOneAddressOrEndpoint_doesNotHelpAnother() {
        AddressRateLimiter limiter = limiter(3, 100);
        for (int i = 0; i < 3; i++) {
            limiter.consume(Endpoint.LOGIN, "203.0.113.7");
        }

        limiter.refund(Endpoint.LOGIN, "203.0.113.8");
        limiter.refund(Endpoint.REGISTER, "203.0.113.7");

        assertThatThrownBy(() -> limiter.consume(Endpoint.LOGIN, "203.0.113.7"))
                .isInstanceOf(TooManyRequestsException.class);
    }

    @Test
    void refund_ofAnAddressNeverSeen_isHarmless_andTracksNothing() {
        AddressRateLimiter limiter = limiter(3, 100);

        limiter.refund(Endpoint.LOGIN, "203.0.113.7");

        assertThat(limiter.trackedAddresses()).isZero();
    }

    @Test
    void anIpv6Address_isCountedByItsSlash64_howeverItIsWritten() {
        AddressRateLimiter limiter = limiter(3, 100);
        limiter.consume(Endpoint.LOGIN, "2001:db8:1:2::1");
        limiter.consume(Endpoint.LOGIN, "2001:0db8:0001:0002:aaaa:bbbb:cccc:dddd");
        limiter.consume(Endpoint.LOGIN, "2001:DB8:1:2:ffff:ffff:ffff:ffff");

        assertThatThrownBy(() -> limiter.consume(Endpoint.LOGIN, "2001:db8:1:2:1234:5678:9abc:def0"))
                .isInstanceOf(TooManyRequestsException.class);
    }

    @Test
    void anotherIpv6Slash64_isNotAffected() {
        AddressRateLimiter limiter = limiter(3, 100);
        for (int i = 0; i < 3; i++) {
            limiter.consume(Endpoint.LOGIN, "2001:db8:1:2::" + (i + 1));
        }

        assertThatCode(() -> limiter.consume(Endpoint.LOGIN, "2001:db8:1:3::1")).doesNotThrowAnyException();
        assertThatCode(() -> limiter.consume(Endpoint.LOGIN, "2001:db8:2:2::1")).doesNotThrowAnyException();
    }

    @Test
    void anIpv4Address_isCountedWhole_notAsAPrefix() {
        AddressRateLimiter limiter = limiter(3, 100);
        for (int i = 0; i < 3; i++) {
            limiter.consume(Endpoint.LOGIN, "203.0.113.7");
        }

        assertThatCode(() -> limiter.consume(Endpoint.LOGIN, "203.0.113.8")).doesNotThrowAnyException();
        assertThatCode(() -> limiter.consume(Endpoint.LOGIN, "203.0.114.7")).doesNotThrowAnyException();
        assertThatThrownBy(() -> limiter.consume(Endpoint.LOGIN, "203.0.113.7"))
                .isInstanceOf(TooManyRequestsException.class);
    }

    @Test
    void anIpv4AddressWrittenInIpv6_isTheSameClientAsItsIpv4Form() {
        AddressRateLimiter limiter = limiter(3, 100);
        limiter.consume(Endpoint.LOGIN, "203.0.113.7");
        limiter.consume(Endpoint.LOGIN, "::ffff:203.0.113.7");
        limiter.consume(Endpoint.LOGIN, "::ffff:cb00:7107");

        assertThatThrownBy(() -> limiter.consume(Endpoint.LOGIN, "203.0.113.7"))
                .isInstanceOf(TooManyRequestsException.class);
    }

    @Test
    void refund_followsTheSameKeyAsConsume_forIpv6() {
        AddressRateLimiter limiter = limiter(3, 100);
        for (int i = 0; i < 3; i++) {
            limiter.consume(Endpoint.LOGIN, "2001:db8:1:2::1");
        }

        limiter.refund(Endpoint.LOGIN, "2001:db8:1:2:9::9");

        assertThatCode(() -> limiter.consume(Endpoint.LOGIN, "2001:db8:1:2::7")).doesNotThrowAnyException();
    }

    @Test
    void anAddressThatIsNotAnAddress_isKeptAsItIs_withoutALookup() {
        assertThat(AddressRateLimiter.clientOf("not:an:address:at:all:zz")).isEqualTo("not:an:address:at:all:zz");
        assertThat(AddressRateLimiter.clientOf(null)).isEqualTo("null");
    }

    @Test
    void theCacheIsBounded() {
        AddressRateLimiter limiter = limiter(60, 50);
        for (int i = 0; i < 5_000; i++) {
            limiter.consume(Endpoint.LOGIN, "10.0." + (i / 250) + "." + (i % 250));
        }

        assertThat(limiter.trackedAddresses()).isLessThanOrEqualTo(50);
    }

    @Test
    void withParallelRequests_exactlyTheLimitGetsThrough() throws Exception {
        AddressRateLimiter limiter = limiter(60, 100);
        int threads = 200;
        AtomicInteger allowed = new AtomicInteger();
        AtomicInteger blocked = new AtomicInteger();
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<?>> done = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                done.add(pool.submit(() -> {
                    start.await();
                    try {
                        limiter.consume(Endpoint.LOGIN, "203.0.113.7");
                        allowed.incrementAndGet();
                    } catch (TooManyRequestsException e) {
                        blocked.incrementAndGet();
                    }
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> f : done) {
                f.get();
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(allowed.get()).isEqualTo(60);
        assertThat(blocked.get()).isEqualTo(threads - 60);
    }
}
