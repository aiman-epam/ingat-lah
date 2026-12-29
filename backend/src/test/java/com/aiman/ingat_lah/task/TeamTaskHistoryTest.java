package com.aiman.ingat_lah.task;

import com.aiman.ingat_lah.TestcontainersConfiguration;
import com.aiman.ingat_lah.common.exception.ResourceNotFoundException;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The history of a team task on a real PostgreSQL, through the services: what each change writes, that a personal task
 * writes nothing, that a rollback leaves no row, and that rows outlive a deleted task. Every test makes its own users and team.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class TeamTaskHistoryTest {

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
    private User outsider;
    private UUID teamId;

    @BeforeEach
    void setUp() {
        leader = user("Leader");
        member = user("Member");
        outsider = user("Outsider");
        teamId = teamService.create(new CreateTeamRequest("Kancil", null), leader.getId()).id();
        inviteService.join(inviteService.create(teamId, leader.getId()).token(), member.getId());
    }

    @Test
    void everyKindOfChange_writesItsRow_inOrder_naming_whoDidIt() {
        UUID id = taskService.create(new CreateTaskRequest("Shared", null, null, null, teamId), leader.getId()).id();
        taskService.assign(id, member.getId(), leader.getId());
        taskService.changeStatus(id, TaskStatus.IN_PROGRESS, member.getId());
        long version = taskService.get(id, member.getId()).version();
        taskService.update(id, new UpdateTaskRequest(version, "Renamed", null, TaskStatus.IN_PROGRESS, TaskPriority.HIGH, null), leader.getId());
        taskService.complete(id, member.getId());
        taskService.delete(id, leader.getId());

        assertThat(rows(id)).containsExactly(
                "CREATED||||" + leader.getId(),
                "ASSIGNED|assignee|" + leader.getId() + "|" + member.getId() + "|" + leader.getId(),
                "STATUS_CHANGED|status|TODO|IN_PROGRESS|" + member.getId(),
                "UPDATED|title|Shared|Renamed|" + leader.getId(),
                "UPDATED|priority|MEDIUM|HIGH|" + leader.getId(),
                "COMPLETED|status|IN_PROGRESS|DONE|" + member.getId(),
                "DELETED||||" + leader.getId());
    }

    @Test
    void aPutThatChangesNothing_writesNothing_andAStatusChangeInAPutIsOneRow() {
        UUID id = taskService.create(new CreateTaskRequest("Shared", "same", null, null, teamId), leader.getId()).id();
        TaskResponse current = taskService.get(id, leader.getId());

        taskService.update(id, new UpdateTaskRequest(current.version(), "Shared", "same", TaskStatus.TODO, TaskPriority.MEDIUM, null), leader.getId());
        assertThat(rows(id)).hasSize(1);

        taskService.update(id, new UpdateTaskRequest(taskService.get(id, leader.getId()).version(), "Shared", "same", TaskStatus.DONE, TaskPriority.MEDIUM, null), leader.getId());
        assertThat(rows(id)).hasSize(2).last().asString().startsWith("COMPLETED|status|TODO|DONE|");
    }

    @Test
    void aPersonalTask_writesNoRows_andHasNoTimeline() {
        UUID id = taskService.create(new CreateTaskRequest("Mine", null, null, null, null), leader.getId()).id();
        taskService.changeStatus(id, TaskStatus.IN_PROGRESS, leader.getId());
        taskService.complete(id, leader.getId());

        assertThat(jdbc.queryForObject("select count(*) from task_history where task_id = ?", Integer.class, id)).isZero();
        assertThatThrownBy(() -> taskService.timeline(id, leader.getId())).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void aChangeThatRollsBack_leavesNoRow() {
        UUID id = taskService.create(new CreateTaskRequest("Shared", null, null, null, teamId), leader.getId()).id();

        transactionTemplate.executeWithoutResult(status -> {
            taskService.changeStatus(id, TaskStatus.IN_PROGRESS, leader.getId());
            taskService.assign(id, member.getId(), leader.getId());
            status.setRollbackOnly();
        });

        assertThat(rows(id)).as("only CREATED").hasSize(1);
        assertThat(taskService.get(id, leader.getId()).status()).isEqualTo(TaskStatus.TODO);
    }

    @Test
    void anyMemberReadsTheTimeline_anOutsiderAndADeletedTaskGetA404_andRowsOutliveTheDeletedTask() {
        UUID id = taskService.create(new CreateTaskRequest("Shared", null, null, null, teamId), leader.getId()).id();
        taskService.changeStatus(id, TaskStatus.IN_PROGRESS, member.getId());
        taskService.complete(id, member.getId());

        TaskTimelineResponse timeline = taskService.timeline(id, member.getId());
        assertThat(timeline.entries()).extracting(TimelineEntry::action)
                .containsExactly(TaskHistoryAction.CREATED, TaskHistoryAction.STATUS_CHANGED, TaskHistoryAction.COMPLETED);
        assertThat(timeline.entries().get(1).changedBy().fullName()).isEqualTo("Member");
        assertThat(timeline.durations().leadTimeSeconds()).isNotNull();
        assertThat(timeline.durations().heldByUserId()).isEqualTo(leader.getId());
        assertThat(taskService.timeline(id, leader.getId()).entries()).hasSize(3);

        assertThatThrownBy(() -> taskService.timeline(id, outsider.getId())).isInstanceOf(ResourceNotFoundException.class);

        taskService.delete(id, leader.getId());
        assertThatThrownBy(() -> taskService.timeline(id, leader.getId())).isInstanceOf(ResourceNotFoundException.class);
        assertThat(jdbc.queryForObject("select count(*) from task_history where task_id = ?", Integer.class, id)).isEqualTo(4);
    }

    @Test
    void whenAMemberLeaves_eachOfTheirTasksGetsAnAssignedRow_naming_whoLeft() {
        UUID first = taskService.create(new CreateTaskRequest("One", null, null, null, teamId), leader.getId()).id();
        UUID second = taskService.create(new CreateTaskRequest("Two", null, null, null, teamId), leader.getId()).id();
        UUID untouched = taskService.create(new CreateTaskRequest("Three", null, null, null, teamId), leader.getId()).id();
        taskService.assign(first, member.getId(), leader.getId());
        taskService.assign(second, member.getId(), leader.getId());

        teamService.leave(teamId, member.getId());

        String left = "ASSIGNED|assignee|" + member.getId() + "||" + member.getId();
        assertThat(rows(first)).last().isEqualTo(left);
        assertThat(rows(second)).last().isEqualTo(left);
        assertThat(rows(untouched)).hasSize(1);
    }

    @Test
    void whenTheLeaderRemovesAMember_theRowNamesTheLeader() {
        UUID id = taskService.create(new CreateTaskRequest("One", null, null, null, teamId), leader.getId()).id();
        taskService.assign(id, member.getId(), leader.getId());

        teamService.removeMember(teamId, member.getId(), leader.getId());

        assertThat(rows(id)).last().isEqualTo("ASSIGNED|assignee|" + member.getId() + "||" + leader.getId());
    }

    private List<String> rows(UUID taskId) {
        return jdbc.query("select action, field, old_value, new_value, changed_by from task_history where task_id = ? order by created_at, id",
                (rs, n) -> String.join("|", rs.getString(1), nullToEmpty(rs.getString(2)), nullToEmpty(rs.getString(3)),
                        nullToEmpty(rs.getString(4)), rs.getString(5)), taskId);
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private User user(String name) {
        User user = new User();
        user.setEmail(UUID.randomUUID() + "@example.com");
        user.setFullName(name);
        return userRepository.save(user);
    }
}
