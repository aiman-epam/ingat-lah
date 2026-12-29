package com.aiman.ingat_lah.team;

import com.aiman.ingat_lah.TestcontainersConfiguration;
import com.aiman.ingat_lah.common.ClockConfig;
import com.aiman.ingat_lah.common.OpaqueTokens;
import com.aiman.ingat_lah.common.exception.ForbiddenException;
import com.aiman.ingat_lah.common.exception.ResourceNotFoundException;
import com.aiman.ingat_lah.task.TaskHistoryRecorder;
import com.aiman.ingat_lah.task.TeamTaskUnassigner;
import com.aiman.ingat_lah.user.User;
import com.aiman.ingat_lah.user.UserRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Invite links against a real PostgreSQL: the whole flow, with the real indexes. Each test rolls back. */
@DataJpaTest
@Import({TestcontainersConfiguration.class, ClockConfig.class, TeamServiceImpl.class, TeamTaskUnassigner.class, TaskHistoryRecorder.class, TeamInviteServiceImpl.class, TeamAccess.class, TeamMapperImpl.class})
@EnableConfigurationProperties(TeamInviteProperties.class)
class TeamInviteServiceDatabaseTest {

    @Autowired
    private TeamServiceImpl teamService;

    @Autowired
    private TeamInviteServiceImpl inviteService;

    @Autowired
    private TeamInviteRepository inviteRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private JdbcTemplate jdbc;

    private User leader;
    private User joiner;
    private UUID teamId;

    @BeforeEach
    void setUp() {
        leader = user("Leader");
        joiner = user("Joiner");
        teamId = teamService.create(new CreateTeamRequest("Kancil", null), leader.getId()).id();
    }

    @Test
    void aValidToken_makesTheUserAMember_andJoiningTwiceLeavesOneMembership() {
        String token = inviteService.create(teamId, leader.getId()).token();
        entityManager.flush();
        entityManager.clear();

        TeamResponse first = inviteService.join(token, joiner.getId());
        TeamResponse second = inviteService.join(token, joiner.getId());

        assertThat(first.role()).isEqualTo(TeamRole.MEMBER);
        assertThat(second.id()).isEqualTo(first.id());
        assertThat(jdbc.queryForObject("select count(*) from team_members where user_id = ?", Integer.class, joiner.getId())).isEqualTo(1);
    }

    @Test
    void manyPeopleCanUseOneLink() {
        String token = inviteService.create(teamId, leader.getId()).token();

        inviteService.join(token, joiner.getId());
        inviteService.join(token, user("Third").getId());

        assertThat(jdbc.queryForObject("select count(*) from team_members where team_id = ?", Integer.class, teamId)).isEqualTo(3);
    }

    @Test
    void aNewLink_killsTheOldToken() {
        String oldToken = inviteService.create(teamId, leader.getId()).token();
        String newToken = inviteService.create(teamId, leader.getId()).token();

        assertThatThrownBy(() -> inviteService.join(oldToken, joiner.getId())).isInstanceOf(ResourceNotFoundException.class);
        assertThat(inviteService.join(newToken, joiner.getId()).role()).isEqualTo(TeamRole.MEMBER);
        assertThat(jdbc.queryForObject("select count(*) from team_invites where team_id = ? and revoked_at is null", Integer.class, teamId)).isEqualTo(1);
    }

    @Test
    void aRevokedLink_nolongerWorks() {
        String token = inviteService.create(teamId, leader.getId()).token();

        inviteService.revoke(teamId, leader.getId());

        assertThatThrownBy(() -> inviteService.join(token, joiner.getId())).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void anExpiredLink_nolongerWorks() {
        String token = inviteService.create(teamId, leader.getId()).token();
        entityManager.flush();
        jdbc.update("update team_invites set expires_at = ? where team_id = ?", java.sql.Timestamp.from(Instant.now().minus(Duration.ofSeconds(1))), teamId);
        entityManager.clear();

        assertThatThrownBy(() -> inviteService.join(token, joiner.getId())).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void aLinkOfADeletedTeam_nolongerWorks() {
        String token = inviteService.create(teamId, leader.getId()).token();
        teamService.delete(teamId, leader.getId());
        entityManager.flush();
        entityManager.clear();

        assertThatThrownBy(() -> inviteService.join(token, joiner.getId())).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void anUnknownToken_isNotFound() {
        assertThatThrownBy(() -> inviteService.join("nothing-like-a-real-token", joiner.getId()))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void aMember_cannotMakeOrRevokeALink() {
        String token = inviteService.create(teamId, leader.getId()).token();
        inviteService.join(token, joiner.getId());

        assertThatThrownBy(() -> inviteService.create(teamId, joiner.getId())).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> inviteService.revoke(teamId, joiner.getId())).isInstanceOf(ForbiddenException.class);
    }

    @Test
    void onlyTheHashIsStored() {
        String token = inviteService.create(teamId, leader.getId()).token();
        entityManager.flush();

        String stored = jdbc.queryForObject("select token_hash from team_invites where team_id = ?", String.class, teamId);

        assertThat(stored).isEqualTo(OpaqueTokens.hash(token)).hasSize(64).isNotEqualTo(token);
    }

    private User user(String name) {
        User user = new User();
        user.setEmail(UUID.randomUUID() + "@example.com");
        user.setFullName(name);
        return userRepository.saveAndFlush(user);
    }
}
