package com.aiman.ingat_lah;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    @Bean
    @ServiceConnection
    PostgreSQLContainer postgresContainer() {
        return new PostgreSQLContainer(DockerImageName.parse("postgres:17-alpine"));
    }

    @Bean
    DynamicPropertyRegistrar jwtSecretRegistrar() {
        return TestJwtSecrets.randomSecretRegistrar();
    }

    /** No test sends mail: this keeps what would be sent, for the tests that read a verification link. */
    @Bean
    @Primary
    RecordingEmailSender recordingEmailSender() {
        return new RecordingEmailSender();
    }

    /**
     * The mail and AI settings have no defaults, so every test context gets harmless ones. The reminder job is off:
     * a test that needs it builds the service itself, and no test sends mail or calls the AI.
     */
    @Bean
    DynamicPropertyRegistrar reminderRegistrar() {
        return registry -> {
            registry.add("spring.mail.username", () -> "test");
            registry.add("spring.mail.password", () -> "test");
            registry.add("app.mail.from", () -> "reminders@example.test");
            registry.add("app.reminder.ai-api-key", () -> "test");
            registry.add("app.reminder.enabled", () -> "false");
        };
    }
}
