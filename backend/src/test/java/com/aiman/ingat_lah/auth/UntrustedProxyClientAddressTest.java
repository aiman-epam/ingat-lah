package com.aiman.ingat_lah.auth;

import com.aiman.ingat_lah.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The request comes from 127.0.0.1, which is not a trusted proxy here, so {@code X-Forwarded-For} is believed by
 * nobody: a client cannot dodge the address limit by inventing addresses. Every request counts as 127.0.0.1.
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "app.login-rate-limit.ip-attempts=3",
                "server.tomcat.remoteip.internal-proxies=10\\.99\\.0\\.1"
        })
@Import(TestcontainersConfiguration.class)
class UntrustedProxyClientAddressTest {

    @LocalServerPort
    private int port;

    private ClientAddressTestSupport server;

    @BeforeEach
    void connect() throws Exception {
        server = new ClientAddressTestSupport(port);
    }

    @Test
    void aMadeUpAddress_doesNotGiveAFreshCount() throws Exception {
        for (int i = 0; i < 3; i++) {
            assertThat(server.wrongLogin("203.0.113." + i)).isEqualTo(401);
        }

        assertThat(server.wrongLogin("203.0.113.200")).isEqualTo(429);
        assertThat(server.wrongLogin(null)).isEqualTo(429);
    }
}
