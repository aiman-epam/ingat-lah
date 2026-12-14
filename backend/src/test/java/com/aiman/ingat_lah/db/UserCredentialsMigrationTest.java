package com.aiman.ingat_lah.db;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

/**
 * V5 moves {@code users.password_hash} into {@code user_credentials}. A fresh database never has data to move, so this
 * migrates a database to V4, fills it with users, and then applies the rest: the real upgrade path.
 */
@Testcontainers
class UserCredentialsMigrationTest {

    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(DockerImageName.parse("postgres:17-alpine"));

    @Test
    void v5_copiesEveryExistingHash_dropsTheColumn_andCascadesOnUserDelete() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(dataSource).target("4").load().migrate();

        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        UUID first = insertUser(jdbc, "first@example.com", "$2a$10$firsthash");
        UUID second = insertUser(jdbc, "second@example.com", "$2a$10$secondhash");
        jdbc.update("update users set created_at = '2025-03-04T05:06:07Z', updated_at = '2025-04-05T06:07:08Z' where id = ?", first);

        Flyway.configure().dataSource(dataSource).load().migrate();

        List<Map<String, Object>> credentials = jdbc.queryForList("select user_id, password_hash from user_credentials");
        assertThat(credentials).extracting(row -> row.get("user_id"), row -> row.get("password_hash"))
                .containsExactlyInAnyOrder(
                        tuple(first, "$2a$10$firsthash"),
                        tuple(second, "$2a$10$secondhash"));
        Map<String, Object> times = jdbc.queryForMap(
                "select created_at, updated_at from user_credentials where user_id = ?", first);
        assertThat(((java.sql.Timestamp) times.get("created_at")).toInstant()).isEqualTo(Instant.parse("2025-03-04T05:06:07Z"));
        assertThat(((java.sql.Timestamp) times.get("updated_at")).toInstant()).isEqualTo(Instant.parse("2025-04-05T06:07:08Z"));
        assertThat(jdbc.queryForObject("""
                select count(*) from information_schema.columns
                where table_name = 'users' and column_name = 'password_hash'""", Integer.class)).isZero();

        jdbc.update("delete from users where id = ?", first);
        assertThat(jdbc.queryForObject("select count(*) from user_credentials", Integer.class)).isEqualTo(1);
    }

    private static UUID insertUser(JdbcTemplate jdbc, String email, String hash) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into users (id, email, password_hash, full_name) values (?, ?, ?, 'Test')", id, email, hash);
        return id;
    }
}
