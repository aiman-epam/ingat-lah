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

/** V9 adds the team tables. It starts from a V8 database that already has users and tasks, which must not change. */
@Testcontainers
class TeamsMigrationTest {

    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(DockerImageName.parse("postgres:17-alpine"));

    @Test
    void v9_appliesOnAnExistingDatabase_andLeavesUsersAndTasksAlone() {
        new JdbcTemplate(new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()))
                .execute("create database v9");
        String url = POSTGRES.getJdbcUrl().replaceFirst("/[^/?]+(\\?|$)", "/v9$1");
        DriverManagerDataSource dataSource = new DriverManagerDataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(dataSource).target("8").load().migrate();
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        UUID userId = UUID.randomUUID();
        jdbc.update("insert into users (id, email, full_name) values (?, 'old@example.com', 'Old')", userId);
        jdbc.update("insert into tasks (id, title, owner_id, assignee_id) values (?, 'Keep me', ?, ?)", UUID.randomUUID(), userId, userId);

        Flyway.configure().dataSource(dataSource).load().migrate();

        assertThat(jdbc.queryForObject("select count(*) from users", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select title from tasks", String.class)).isEqualTo("Keep me");
        assertThat(jdbc.queryForObject("select count(*) from teams", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from team_members", Integer.class)).isZero();
    }
}
