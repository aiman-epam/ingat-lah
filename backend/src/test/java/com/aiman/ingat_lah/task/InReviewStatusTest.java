package com.aiman.ingat_lah.task;

import com.aiman.ingat_lah.TestcontainersConfiguration;
import com.aiman.ingat_lah.common.exception.BadRequestException;
import com.aiman.ingat_lah.team.CreateTeamRequest;
import com.aiman.ingat_lah.team.TeamInviteService;
import com.aiman.ingat_lah.team.TeamService;
import com.aiman.ingat_lah.user.User;
import com.aiman.ingat_lah.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** IN_REVIEW (BE 7.4, #95) on a real PostgreSQL: team tasks only, not finished, filtered, sorted and recorded. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class InReviewStatusTest {

    @Autowired
    private TaskService taskService;
    @Autowired
    private TeamService teamService;
    @Autowired
    private TeamInviteService inviteService;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private JdbcTemplate jdbc;

    private User leader;
    private User member;
    private UUID teamId;

    @BeforeEach
    void setUp() {
        leader = user("Leader");
        member = user("Member");
        teamId = teamService.create(new CreateTeamRequest("Review", null), leader.getId()).id();
        inviteService.join(inviteService.create(teamId, leader.getId()).token(), member.getId());
    }

    @Test
    void aMemberMovesATeamTaskIntoReviewAndOutAgain_andTheTimelineShowsBothMoves() {
        UUID id = teamTask("Check me");
        assertThat(taskService.changeStatus(id, TaskStatus.IN_REVIEW, member.getId()).status()).isEqualTo(TaskStatus.IN_REVIEW);
        assertThat(taskService.changeStatus(id, TaskStatus.IN_PROGRESS, leader.getId()).status()).isEqualTo(TaskStatus.IN_PROGRESS);

        assertThat(taskService.timeline(id, member.getId()).entries())
                .extracting(TimelineEntry::action, TimelineEntry::oldValue, TimelineEntry::newValue)
                .contains(
                        org.assertj.core.groups.Tuple.tuple(TaskHistoryAction.STATUS_CHANGED, "TODO", "IN_REVIEW"),
                        org.assertj.core.groups.Tuple.tuple(TaskHistoryAction.STATUS_CHANGED, "IN_REVIEW", "IN_PROGRESS"));
    }

    @Test
    void inReviewIsNotFinished_andLeavingDoneForItClearsCompletedAt() {
        UUID id = teamTask("Check me");
        assertThat(taskService.changeStatus(id, TaskStatus.IN_REVIEW, member.getId()).completedAt()).isNull();

        taskService.complete(id, member.getId());
        assertThat(taskService.get(id, member.getId()).completedAt()).isNotNull();
        assertThat(taskService.changeStatus(id, TaskStatus.IN_REVIEW, member.getId()).completedAt()).isNull();
    }

    @Test
    void inReviewOnAPersonalTask_isABadRequest_byPatchAndByPut() {
        UUID id = taskService.create(new CreateTaskRequest("Mine", null, null, null, null), leader.getId()).id();
        assertThatThrownBy(() -> taskService.changeStatus(id, TaskStatus.IN_REVIEW, leader.getId()))
                .isInstanceOf(BadRequestException.class);

        long version = taskService.get(id, leader.getId()).version();
        assertThatThrownBy(() -> taskService.update(id,
                new UpdateTaskRequest(version, "Mine", null, TaskStatus.IN_REVIEW, TaskPriority.MEDIUM, null), leader.getId()))
                .isInstanceOf(BadRequestException.class);
        assertThat(taskService.get(id, leader.getId()).status()).isEqualTo(TaskStatus.TODO);
    }

    @Test
    void theDatabaseRefusesInReviewOnAPersonalTask() {
        UUID id = taskService.create(new CreateTaskRequest("Mine", null, null, null, null), leader.getId()).id();
        assertThatThrownBy(() -> jdbc.update("update tasks set status = 'IN_REVIEW' where id = ?", id))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ck_tasks_in_review_team");
    }

    @Test
    void theStatusFilterAndTheStatusSort_knowInReview() {
        UUID todo = teamTask("a todo");
        UUID progress = teamTask("b progress");
        UUID review = teamTask("c review");
        UUID done = teamTask("d done");
        taskService.changeStatus(progress, TaskStatus.IN_PROGRESS, leader.getId());
        taskService.changeStatus(review, TaskStatus.IN_REVIEW, leader.getId());
        taskService.complete(done, leader.getId());

        assertThat(taskService.search(TaskStatus.IN_REVIEW, null, teamId, PageRequest.of(0, 20), member.getId()).content())
                .extracting(TaskResponse::id).containsExactly(review);

        List<UUID> sorted = taskService.search(null, null, teamId, PageRequest.of(0, 20, Sort.by("status")), member.getId())
                .content().stream().map(TaskResponse::id).toList();
        assertThat(sorted).containsExactly(todo, progress, review, done);
    }

    private UUID teamTask(String title) {
        return taskService.create(new CreateTaskRequest(title, null, null, null, teamId), leader.getId()).id();
    }

    private User user(String name) {
        User user = new User();
        user.setEmail(UUID.randomUUID() + "@example.com");
        user.setFullName(name);
        return userRepository.save(user);
    }
}
