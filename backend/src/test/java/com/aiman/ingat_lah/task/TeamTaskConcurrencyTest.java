package com.aiman.ingat_lah.task;

import com.aiman.ingat_lah.TestcontainersConfiguration;
import com.aiman.ingat_lah.common.exception.BadRequestException;
import com.aiman.ingat_lah.common.exception.ResourceNotFoundException;
import com.aiman.ingat_lah.team.CreateTeamRequest;
import com.aiman.ingat_lah.team.TeamInviteService;
import com.aiman.ingat_lah.team.TeamService;
import com.aiman.ingat_lah.user.User;
import com.aiman.ingat_lah.user.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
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
 * A member is removed while someone assigns them a task, or while they add a task to the board. The removal is held
 * open (not committed) while the other request starts, so that request must wait and then see the member gone. Real
 * PostgreSQL and real commits, so the rows are removed after each test.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class TeamTaskConcurrencyTest {

    @Autowired
    private TaskService taskService;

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

    private User leader;
    private User member;
    private UUID teamId;

    @BeforeEach
    void setUp() {
        leader = user("Leader");
        member = user("Member");
        teamId = teamService.create(new CreateTeamRequest("Kancil", null), leader.getId()).id();
        inviteService.join(inviteService.create(teamId, leader.getId()).token(), member.getId());
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("delete from task_history where team_id = ?", teamId);
        jdbc.update("delete from tasks where team_id = ?", teamId);
        jdbc.update("delete from team_invites where team_id = ?", teamId);
        jdbc.update("delete from team_members where team_id = ?", teamId);
        jdbc.update("delete from teams where id = ?", teamId);
        jdbc.update("delete from users where email like '%@task-concurrency.test'");
    }

    @Test
    void anAssignThatStartsWhileTheMemberIsBeingRemoved_waitsAndThenRefusesThem() throws Exception {
        UUID taskId = taskService.create(new CreateTaskRequest("Shared", null, null, null, teamId), leader.getId()).id();

        CompletableFuture<Void> removal = removalHeldOpen();
        CompletableFuture<TaskResponse> assign = CompletableFuture.supplyAsync(() -> taskService.assign(taskId, member.getId(), leader.getId()));
        assertThatThrownBy(() -> assign.get(500, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);

        release(removal);
        assertThatThrownBy(() -> assign.get(10, TimeUnit.SECONDS))
                .isInstanceOf(ExecutionException.class)
                .hasRootCauseInstanceOf(BadRequestException.class);
        assertThat(taskService.get(taskId, leader.getId()).assignee().id()).as("still the creator").isEqualTo(leader.getId());
    }

    @Test
    void aTaskAddedWhileTheMemberIsBeingRemoved_waitsAndThenIsRefused() throws Exception {
        CompletableFuture<Void> removal = removalHeldOpen();
        CompletableFuture<TaskResponse> create = CompletableFuture.supplyAsync(
                () -> taskService.create(new CreateTaskRequest("Late", null, null, null, teamId), member.getId()));
        assertThatThrownBy(() -> create.get(500, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);

        release(removal);
        assertThatThrownBy(() -> create.get(10, TimeUnit.SECONDS))
                .isInstanceOf(ExecutionException.class)
                .hasRootCauseInstanceOf(ResourceNotFoundException.class);
    }

    private final CountDownLatch removed = new CountDownLatch(1);
    private final CountDownLatch commit = new CountDownLatch(1);

    private CompletableFuture<Void> removalHeldOpen() throws InterruptedException {
        CompletableFuture<Void> removal = CompletableFuture.runAsync(() -> transactionTemplate.executeWithoutResult(status -> {
            teamService.removeMember(teamId, member.getId(), leader.getId());
            removed.countDown();
            await(commit);
        }));
        assertThat(removed.await(10, TimeUnit.SECONDS)).isTrue();
        return removal;
    }

    private void release(CompletableFuture<Void> removal) throws Exception {
        commit.countDown();
        removal.get(10, TimeUnit.SECONDS);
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
        user.setEmail(UUID.randomUUID() + "@task-concurrency.test");
        user.setFullName(name);
        return userRepository.save(user);
    }
}
