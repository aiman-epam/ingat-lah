package com.aiman.ingat_lah.db;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * V15 adds {@code users.email_verified_at}. The accounts that exist before it must count as verified, or every one of
 * them would be locked out of login. This migrates to V14 with users in place, then applies V15.
 */
@Testcontainers
class EmailVerificationMigrationTest {

    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(DockerImageName.parse("postgres:17-alpine"));

    @Test
    void v15_marksEveryExistingUserVerified_atTheTimeTheyJoined_andAllowsOneLinkPerUser() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(dataSource).target("14").load().migrate();

        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        UUID user = UUID.randomUUID();
        jdbc.update("insert into users (id, email, full_name) values (?, 'old@example.com', 'Old User')", user);

        Flyway.configure().dataSource(dataSource).load().migrate();

        assertThat(jdbc.queryForObject("select email_verified_at = created_at from users where id = ?", Boolean.class, user))
                .isTrue();
        insertLink(jdbc, user, "hash-one");
        assertThatThrownBy(() -> insertLink(jdbc, user, "hash-two")).as("one link per user").isNotNull();
    }

    private static void insertLink(JdbcTemplate jdbc, UUID user, String hash) {
        jdbc.update("insert into email_verifications (id, user_id, token_hash, expires_at, last_sent_at, window_started_at, send_count) "
                + "values (?, ?, ?, now(), now(), now(), 1)",
                UUID.randomUUID(), user, hash);
    }
}
