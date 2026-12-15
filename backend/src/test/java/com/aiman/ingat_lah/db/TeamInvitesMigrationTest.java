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

/** V10 adds the invite table. It starts from a V9 database that already has a team with members, which must not change. */
@Testcontainers
class TeamInvitesMigrationTest {

    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(DockerImageName.parse("postgres:17-alpine"));

    @Test
    void v10_appliesOnADatabaseThatAlreadyHasTeams_andLeavesThemAlone() {
        new JdbcTemplate(new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()))
                .execute("create database v10");
        String url = POSTGRES.getJdbcUrl().replaceFirst("/[^/?]+(\\?|$)", "/v10$1");
        DriverManagerDataSource dataSource = new DriverManagerDataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(dataSource).target("9").load().migrate();
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        UUID userId = UUID.randomUUID();
        UUID teamId = UUID.randomUUID();
        jdbc.update("insert into users (id, email, full_name) values (?, 'old@example.com', 'Old')", userId);
        jdbc.update("insert into teams (id, name) values (?, 'Kancil')", teamId);
        jdbc.update("insert into team_members (id, team_id, user_id, role) values (?, ?, ?, 'LEADER')", UUID.randomUUID(), teamId, userId);

        Flyway.configure().dataSource(dataSource).load().migrate();

        assertThat(jdbc.queryForObject("select name from teams", String.class)).isEqualTo("Kancil");
        assertThat(jdbc.queryForObject("select role from team_members", String.class)).isEqualTo("LEADER");
        assertThat(jdbc.queryForObject("select count(*) from team_invites", Integer.class)).isZero();
    }
}
