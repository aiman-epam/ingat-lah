package com.aiman.ingat_lah.team;

import com.aiman.ingat_lah.TestcontainersConfiguration;
import com.aiman.ingat_lah.user.User;
import com.aiman.ingat_lah.user.UserRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Which tokens open a team, and the one-active-link rule in the database. Real PostgreSQL. */
@DataJpaTest
@Import(TestcontainersConfiguration.class)
class TeamInviteRepositoryTest {

    @Autowired
    private TeamInviteRepository inviteRepository;

    @Autowired
    private TeamRepository teamRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private EntityManager entityManager;

    private User leader;
    private Team team;
    private final Instant now = Instant.now();

    @BeforeEach
    void setUp() {
        leader = new User();
        leader.setEmail(UUID.randomUUID() + "@example.com");
        leader.setFullName("Leader");
        userRepository.saveAndFlush(leader);
        team = team("Kancil");
    }

    @Test
    void findOpenTeamId_findsAValidToken() {
        invite(team, "valid", now.plus(Duration.ofDays(1)));

        assertThat(inviteRepository.findOpenTeamId("valid", now)).contains(team.getId());
    }

    @Test
    void findOpenTeamId_ignoresUnknownExpiredAndRevokedTokens() {
        invite(team, "expired", now.minus(Duration.ofSeconds(1)));
        Team other = team("Other");
        TeamInvite revoked = invite(other, "revoked", now.plus(Duration.ofDays(1)));
        revoked.revoke(now);
        inviteRepository.saveAndFlush(revoked);
        entityManager.clear();

        assertThat(inviteRepository.findOpenTeamId("unknown", now)).isEmpty();
        assertThat(inviteRepository.findOpenTeamId("expired", now)).isEmpty();
        assertThat(inviteRepository.findOpenTeamId("revoked", now)).isEmpty();
    }

    @Test
    void findOpenTeamId_ignoresATokenOfADeletedTeam() {
        invite(team, "valid", now.plus(Duration.ofDays(1)));
        team.markDeleted(now);
        teamRepository.saveAndFlush(team);
        entityManager.clear();

        assertThat(inviteRepository.findOpenTeamId("valid", now)).isEmpty();
    }

    @Test
    void aSecondActiveLink_isRejectedByTheDatabase() {
        invite(team, "first", now.plus(Duration.ofDays(1)));

        assertThatThrownBy(() -> invite(team, "second", now.plus(Duration.ofDays(1))))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("uk_team_invites_one_active");
    }

    @Test
    void aNewLinkIsAllowed_onceTheOldOneIsRevoked() {
        TeamInvite first = invite(team, "first", now.plus(Duration.ofDays(1)));
        first.revoke(now);
        inviteRepository.saveAndFlush(first);

        invite(team, "second", now.plus(Duration.ofDays(1)));

        assertThat(inviteRepository.findByTeamIdAndRevokedAtIsNull(team.getId())).isPresent();
    }

    @Test
    void theSameTokenHashTwice_isRejectedByTheDatabase() {
        invite(team, "same", now.plus(Duration.ofDays(1)));
        Team other = team("Other");

        assertThatThrownBy(() -> invite(other, "same", now.plus(Duration.ofDays(1))))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("uk_team_invites_token_hash");
    }

    private TeamInvite invite(Team forTeam, String tokenHash, Instant expiresAt) {
        return inviteRepository.saveAndFlush(TeamInvite.of(forTeam, leader, tokenHash, expiresAt));
    }

    private Team team(String name) {
        Team created = new Team();
        created.setName(name);
        return teamRepository.saveAndFlush(created);
    }
}
