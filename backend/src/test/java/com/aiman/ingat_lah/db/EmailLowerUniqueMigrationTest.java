package com.aiman.ingat_lah.db;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** V8 adds a unique index on lower(email). Both tests start from a V7 database that already has users. */
@Testcontainers
class EmailLowerUniqueMigrationTest {

    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(DockerImageName.parse("postgres:17-alpine"));

    @Test
    void v8_appliesOnExistingUsers_andTheDatabaseRejectsAnEmailThatDiffersOnlyInCase() {
        DriverManagerDataSource dataSource = freshDatabaseAt7("v8_ok");
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        insertUser(jdbc, "existing@example.com");

        Flyway.configure().dataSource(dataSource).load().migrate();

        insertUser(jdbc, "a@x.com");
        assertThatThrownBy(() -> insertUser(jdbc, "A@x.com"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("uk_users_email_lower");
        assertThat(jdbc.queryForObject("select count(*) from users", Integer.class)).isEqualTo(2);
    }

    @Test
    void v8_stopsAndNamesTheEmails_whenExistingRowsCollideInCase() {
        DriverManagerDataSource dataSource = freshDatabaseAt7("v8_dup");
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        insertUser(jdbc, "Dup@example.com");
        insertUser(jdbc, "dup@example.com");

        assertThatThrownBy(() -> Flyway.configure().dataSource(dataSource).load().migrate())
                .isInstanceOf(FlywayException.class)
                .hasMessageContaining("dup@example.com");
    }

    private static DriverManagerDataSource freshDatabaseAt7(String name) {
        new JdbcTemplate(new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()))
                .execute("create database " + name);
        String url = POSTGRES.getJdbcUrl().replaceFirst("/[^/?]+(\\?|$)", "/" + name + "$1");
        DriverManagerDataSource dataSource = new DriverManagerDataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(dataSource).target("7").load().migrate();
        return dataSource;
    }

    private static void insertUser(JdbcTemplate jdbc, String email) {
        jdbc.update("insert into users (id, email, full_name) values (?, ?, 'Test')", UUID.randomUUID(), email);
    }
}
