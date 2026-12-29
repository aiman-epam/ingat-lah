package com.aiman.ingat_lah.team;

import com.aiman.ingat_lah.TestcontainersConfiguration;
import com.aiman.ingat_lah.common.exception.ForbiddenException;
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
 * A leader hands over, and at the same moment the same person tries to delete the team. The hand-over is held open
 * (not committed) while the delete starts, so the delete must wait for it and then see the new role. Real PostgreSQL,
 * real commits, so the rows are removed after each test.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class TeamConcurrencyTest {

    @Autowired
    private TeamService teamService;

    @Autowired
    private TeamMemberRepository memberRepository;

    @Autowired
    private TeamRepository teamRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private JdbcTemplate jdbc;

    private UUID teamId;

    @AfterEach
    void cleanUp() {
        jdbc.update("delete from team_members where team_id = ?", teamId);
        jdbc.update("delete from teams where id = ?", teamId);
        jdbc.update("delete from users where email like '%@concurrency.test'");
    }

    @Test
    void aLeaderWhoJustHandedOver_cannotDeleteTheTeamWithTheOldRole() throws Exception {
        User leader = user("Leader");
        User member = user("Member");
        teamId = teamService.create(new CreateTeamRequest("Kancil", null), leader.getId()).id();
        transactionTemplate.executeWithoutResult(status -> memberRepository.save(
                TeamMember.of(teamRepository.findById(teamId).orElseThrow(), member, TeamRole.MEMBER)));

        CountDownLatch handedOver = new CountDownLatch(1);
        CountDownLatch commit = new CountDownLatch(1);
        CompletableFuture<Void> handOver = CompletableFuture.runAsync(() -> transactionTemplate.executeWithoutResult(status -> {
            teamService.handOverLeadership(teamId, member.getId(), leader.getId());
            handedOver.countDown();
            await(commit);
        }));
        assertThat(handedOver.await(10, TimeUnit.SECONDS)).isTrue();

        CompletableFuture<Void> delete = CompletableFuture.runAsync(() -> teamService.delete(teamId, leader.getId()));
        assertThatThrownBy(() -> delete.get(500, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);

        commit.countDown();
        handOver.get(10, TimeUnit.SECONDS);
        assertThatThrownBy(() -> delete.get(10, TimeUnit.SECONDS))
                .isInstanceOf(ExecutionException.class)
                .hasRootCauseInstanceOf(ForbiddenException.class);
        assertThat(teamService.get(teamId, member.getId()).role()).isEqualTo(TeamRole.LEADER);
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
        user.setEmail(UUID.randomUUID() + "@concurrency.test");
        user.setFullName(name);
        return userRepository.save(user);
    }
}
