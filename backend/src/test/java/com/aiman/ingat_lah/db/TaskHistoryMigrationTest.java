package com.aiman.ingat_lah.db;

import org.flywaydb.core.Flyway;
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

/** V12 adds the history table. It starts from a V11 database that already has a team task, which must not change. */
@Testcontainers
class TaskHistoryMigrationTest {

    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(DockerImageName.parse("postgres:17-alpine"));

    @Test
    void v12_appliesOnADatabaseWithTeamTasks_andOnlyKnownActionsAreAccepted() {
        new JdbcTemplate(new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()))
                .execute("create database v12");
        String url = POSTGRES.getJdbcUrl().replaceFirst("/[^/?]+(\\?|$)", "/v12$1");
        DriverManagerDataSource dataSource = new DriverManagerDataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(dataSource).target("11").load().migrate();
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        UUID userId = UUID.randomUUID();
        UUID teamId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        jdbc.update("insert into users (id, email, full_name) values (?, 'old@example.com', 'Old')", userId);
        jdbc.update("insert into teams (id, name) values (?, 'Kancil')", teamId);
        jdbc.update("insert into tasks (id, title, owner_id, assignee_id, team_id) values (?, 'Keep me', ?, ?, ?)", taskId, userId, userId, teamId);

        Flyway.configure().dataSource(dataSource).load().migrate();

        assertThat(jdbc.queryForObject("select title from tasks", String.class)).isEqualTo("Keep me");
        assertThat(jdbc.queryForObject("select count(*) from task_history", Integer.class)).isZero();
        jdbc.update("insert into task_history (id, task_id, team_id, changed_by, action) values (?, ?, ?, ?, 'CREATED')",
                UUID.randomUUID(), taskId, teamId, userId);
        assertThatThrownBy(() -> jdbc.update("insert into task_history (id, task_id, team_id, changed_by, action) values (?, ?, ?, ?, 'MADE_UP')",
                UUID.randomUUID(), taskId, teamId, userId)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("insert into task_history (id, task_id, team_id, changed_by, action) values (?, ?, ?, ?, 'CREATED')",
                UUID.randomUUID(), UUID.randomUUID(), teamId, userId)).as("the task must exist").isInstanceOf(DataIntegrityViolationException.class);
    }
}
