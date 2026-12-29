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

/** V16 adds teams.description. It starts from a V15 database that already has a team, which must keep its data. */
@Testcontainers
class TeamDescriptionMigrationTest {

    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(DockerImageName.parse("postgres:17-alpine"));

    @Test
    void v16_keepsExistingTeams_withNoDescription_andLimitsTheLength() {
        new JdbcTemplate(new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()))
                .execute("create database v16");
        String url = POSTGRES.getJdbcUrl().replaceFirst("/[^/?]+(\\?|$)", "/v16$1");
        DriverManagerDataSource dataSource = new DriverManagerDataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(dataSource).target("15").load().migrate();
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        UUID teamId = UUID.randomUUID();
        jdbc.update("insert into teams (id, name) values (?, 'Old team')", teamId);

        Flyway.configure().dataSource(dataSource).load().migrate();

        assertThat(jdbc.queryForObject("select name from teams where id = ?", String.class, teamId)).isEqualTo("Old team");
        assertThat(jdbc.queryForObject("select description from teams where id = ?", String.class, teamId)).isNull();
        assertThatThrownBy(() -> jdbc.update("update teams set description = ? where id = ?", "x".repeat(501), teamId))
                .hasMessageContaining("value too long");
    }
}
