package com.aiman.ingat_lah.team;

import com.aiman.ingat_lah.TestcontainersConfiguration;
import com.aiman.ingat_lah.common.exception.ResourceNotFoundException;
import com.aiman.ingat_lah.user.User;
import com.aiman.ingat_lah.user.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The leader revokes the link while someone joins with it. The revoke is held open (not committed) while the join
 * starts, so the join must wait for it and then find the token gone. Real PostgreSQL and real commits, so the rows
 * are removed after the test.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class TeamInviteConcurrencyTest {

    @Autowired
    private TeamService teamService;

    @Autowired
    private TeamInviteService inviteService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private JdbcTemplate jdbc;

    private UUID teamId;

    @AfterEach
    void cleanUp() {
        jdbc.update("delete from team_invites where team_id = ?", teamId);
        jdbc.update("delete from team_members where team_id = ?", teamId);
        jdbc.update("delete from teams where id = ?", teamId);
        jdbc.update("delete from users where email like '%@invite-concurrency.test'");
    }

    @Test
    void aJoinThatStartsWhileTheLinkIsBeingRevoked_waitsAndThenFindsItGone() throws Exception {
        User leader = user("Leader");
        User joiner = user("Joiner");
        teamId = teamService.create(new CreateTeamRequest("Kancil", null), leader.getId()).id();
        String token = inviteService.create(teamId, leader.getId()).token();

        CountDownLatch revoked = new CountDownLatch(1);
        CountDownLatch commit = new CountDownLatch(1);
        CompletableFuture<Void> revoke = CompletableFuture.runAsync(() -> transactionTemplate.executeWithoutResult(status -> {
            inviteService.revoke(teamId, leader.getId());
            revoked.countDown();
            await(commit);
        }));
        assertThat(revoked.await(10, TimeUnit.SECONDS)).isTrue();

        CompletableFuture<TeamResponse> join = CompletableFuture.supplyAsync(() -> inviteService.join(token, joiner.getId()));
        assertThatThrownBy(() -> join.get(500, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);

        commit.countDown();
        revoke.get(10, TimeUnit.SECONDS);
        assertThatThrownBy(() -> join.get(10, TimeUnit.SECONDS))
                .isInstanceOf(ExecutionException.class)
                .hasRootCauseInstanceOf(ResourceNotFoundException.class);
        assertThat(jdbc.queryForObject("select count(*) from team_members where team_id = ?", Integer.class, teamId)).isEqualTo(1);
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private User user(String name) {
        User user = new User();
        user.setEmail(UUID.randomUUID() + "@invite-concurrency.test");
        user.setFullName(name);
        return userRepository.save(user);
    }
}
