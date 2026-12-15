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

/**
 * V7 adds {@code tasks.version}. A fresh database has no tasks, so this migrates to V6, creates tasks, and then
 * applies V7: the tasks that already exist must start at version 0 and keep their data.
 */
@Testcontainers
class TaskVersionMigrationTest {

    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(DockerImageName.parse("postgres:17-alpine"));

    @Test
    void v7_givesEveryExistingTaskVersionZero_andKeepsItsData() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(dataSource).target("6").load().migrate();

        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        UUID user = UUID.randomUUID();
        jdbc.update("insert into users (id, email, full_name) values (?, 'owner@example.com', 'Owner')", user);
        UUID first = insertTask(jdbc, user, "First task");
        UUID second = insertTask(jdbc, user, "Second task");

        Flyway.configure().dataSource(dataSource).load().migrate();

        assertThat(jdbc.queryForObject("select version from tasks where id = ?", Long.class, first)).isZero();
        assertThat(jdbc.queryForObject("select version from tasks where id = ?", Long.class, second)).isZero();
        assertThat(jdbc.queryForObject("select title from tasks where id = ?", String.class, second)).isEqualTo("Second task");
    }

    private static UUID insertTask(JdbcTemplate jdbc, UUID owner, String title) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into tasks (id, title, owner_id, assignee_id) values (?, ?, ?, ?)", id, title, owner, owner);
        return id;
    }
}
