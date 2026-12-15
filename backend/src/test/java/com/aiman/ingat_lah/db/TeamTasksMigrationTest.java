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

/** V11 adds tasks.team_id and lets assignee_id be null. It starts from a V10 database that already has tasks. */
@Testcontainers
class TeamTasksMigrationTest {

    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(DockerImageName.parse("postgres:17-alpine"));

    @Test
    void v11_keepsExistingTasksPersonal_andAllowsAnUnassignedTeamTask() {
        new JdbcTemplate(new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()))
                .execute("create database v11");
        String url = POSTGRES.getJdbcUrl().replaceFirst("/[^/?]+(\\?|$)", "/v11$1");
        DriverManagerDataSource dataSource = new DriverManagerDataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(dataSource).target("10").load().migrate();
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        UUID userId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        jdbc.update("insert into users (id, email, full_name) values (?, 'old@example.com', 'Old')", userId);
        jdbc.update("insert into tasks (id, title, owner_id, assignee_id) values (?, 'Keep me', ?, ?)", taskId, userId, userId);
        assertThatThrownBy(() -> jdbc.update("update tasks set assignee_id = null")).as("V10 still needs an assignee")
                .isInstanceOf(DataIntegrityViolationException.class);

        Flyway.configure().dataSource(dataSource).load().migrate();

        assertThat(jdbc.queryForObject("select team_id from tasks where id = ?", UUID.class, taskId)).as("an old task is personal").isNull();
        assertThat(jdbc.queryForObject("select assignee_id from tasks where id = ?", UUID.class, taskId)).isEqualTo(userId);
        jdbc.update("update tasks set assignee_id = null where id = ?", taskId);
        assertThat(jdbc.queryForObject("select assignee_id from tasks where id = ?", UUID.class, taskId)).isNull();
        assertThatThrownBy(() -> jdbc.update("update tasks set team_id = ? where id = ?", UUID.randomUUID(), taskId))
                .as("a team id must be a real team").isInstanceOf(DataIntegrityViolationException.class);
    }
}
