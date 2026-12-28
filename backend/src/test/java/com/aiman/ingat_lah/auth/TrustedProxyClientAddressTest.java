package com.aiman.ingat_lah.auth;

import com.aiman.ingat_lah.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The request comes from 127.0.0.1, which is a trusted proxy here (the default), so {@code X-Forwarded-For} says who
 * the client is. The address limit is 3, so the fourth request from one address is the first to be refused.
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "app.login-rate-limit.ip-attempts=3")
@Import(TestcontainersConfiguration.class)
class TrustedProxyClientAddressTest {

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    private ClientAddressTestSupport server;

    @BeforeEach
    void connect() throws Exception {
        server = new ClientAddressTestSupport(port);
    }

    @Test
    void anAddressInTheHeader_isCountedOnItsOwn() throws Exception {
        for (int i = 0; i < 3; i++) {
            assertThat(server.wrongLogin("203.0.113.5")).isEqualTo(401);
        }

        assertThat(server.wrongLogin("203.0.113.5")).isEqualTo(429);
        assertThat(server.wrongLogin("203.0.113.6")).isEqualTo(401);
    }

    @Test
    void anIpv6ClientRotatingInsideItsSlash64_isStillOneClient() throws Exception {
        for (int i = 1; i <= 3; i++) {
            assertThat(server.wrongLogin("2001:db8:aa:bb::" + i)).isEqualTo(401);
        }

        assertThat(server.wrongLogin("2001:db8:aa:bb:1234:5678:9abc:def0")).isEqualTo(429);
        assertThat(server.wrongLogin("2001:db8:aa:cc::1")).isEqualTo(401);
    }

    @Test
    void anAddressMadeUpAtTheFrontOfTheHeader_isIgnored() throws Exception {
        // a proxy adds the real address at the end, so what a client puts before it does not change who it is
        for (int i = 0; i < 3; i++) {
            assertThat(server.wrongLogin("198.51.100." + i + ", 203.0.113.9")).isEqualTo(401);
        }

        assertThat(server.wrongLogin("198.51.100.99, 203.0.113.9")).isEqualTo(429);
    }

    @Test
    void successfulLogins_doNotUseUpTheAddress_butFailedOnesStillDo() throws Exception {
        String email = java.util.UUID.randomUUID() + "@example.com";
        assertThat(server.register(email, "supersecret1", "203.0.113.21")).isEqualTo(202);
        jdbc.update("update users set email_verified_at = now() where email = ?", email);

        // ten good logins from an address that is allowed three: each one is refunded
        for (int i = 0; i < 10; i++) {
            assertThat(server.login(email, "supersecret1", "203.0.113.20")).isEqualTo(200);
        }

        // the refund gave back one attempt each time, not the failed ones' attempts
        for (int i = 0; i < 3; i++) {
            assertThat(server.wrongLogin("203.0.113.20")).isEqualTo(401);
        }
        assertThat(server.wrongLogin("203.0.113.20")).isEqualTo(429);
        assertThat(server.login(email, "supersecret1", "203.0.113.20")).isEqualTo(429);
    }

    @Test
    void registrations_areNeverRefunded() throws Exception {
        for (int i = 0; i < 3; i++) {
            assertThat(server.register(java.util.UUID.randomUUID() + "@example.com", "supersecret1", "203.0.113.30"))
                    .isEqualTo(202);
        }

        assertThat(server.register(java.util.UUID.randomUUID() + "@example.com", "supersecret1", "203.0.113.30"))
                .isEqualTo(429);
    }

    @Test
    void withParallelRequests_exactlyTheLimitGetsThrough() throws Exception {
        int threads = 20;
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        List<Integer> statuses = new ArrayList<>();
        try {
            List<Future<Integer>> done = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                done.add(pool.submit(() -> {
                    start.await();
                    return server.wrongLogin("203.0.113.10");
                }));
            }
            start.countDown();
            for (Future<Integer> f : done) {
                statuses.add(f.get());
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(statuses).filteredOn(s -> s == 401).hasSize(3);
        assertThat(statuses).filteredOn(s -> s == 429).hasSize(threads - 3);
    }
}
