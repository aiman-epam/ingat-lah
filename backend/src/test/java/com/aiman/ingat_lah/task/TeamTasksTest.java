package com.aiman.ingat_lah.task;

import com.aiman.ingat_lah.TestcontainersConfiguration;
import com.aiman.ingat_lah.common.PageResponse;
import com.aiman.ingat_lah.common.exception.BadRequestException;
import com.aiman.ingat_lah.common.exception.ForbiddenException;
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
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Team tasks on a real PostgreSQL, through the services: who sees what, who may change what, and what a task looks like
 * when its assignee leaves. Every test makes its own users and team, so tests do not see each other's rows.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class TeamTasksTest {

    private static final Pageable FIRST_100 = PageRequest.of(0, 100);

    @Autowired
    private TaskService taskService;

    @Autowired
    private TeamService teamService;

    @Autowired
    private TeamInviteService inviteService;

    @Autowired
    private UserRepository userRepository;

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
    void aMemberCreatesATeamTask_andAnOutsiderCannot() {
        TaskResponse task = taskService.create(teamTask("Shared"), leader.getId());

        assertThat(task.teamId()).isEqualTo(teamId);
        assertThat(task.assignee().id()).isEqualTo(leader.getId());
        assertThatThrownBy(() -> taskService.create(teamTask("Sneaky"), outsider.getId()))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void everyMemberSeesATeamTask_andAnOutsiderGetsA404() {
        UUID id = taskService.create(teamTask("Shared"), leader.getId()).id();

        assertThat(taskService.get(id, member.getId()).title()).isEqualTo("Shared");
        assertThatThrownBy(() -> taskService.get(id, outsider.getId())).isInstanceOf(ResourceNotFoundException.class);
        assertThat(titles(taskService.search(null, null, teamId, FIRST_100, member.getId()))).containsExactly("Shared");
        assertThat(taskService.search(null, null, teamId, FIRST_100, outsider.getId()).content()).isEmpty();
    }

    @Test
    void aPersonalTask_staysPrivate_evenFromTeammates() {
        UUID id = taskService.create(personal("Mine"), leader.getId()).id();

        assertThatThrownBy(() -> taskService.get(id, member.getId())).isInstanceOf(ResourceNotFoundException.class);
        assertThat(taskService.search(null, null, null, FIRST_100, member.getId()).content()).isEmpty();
    }

    @Test
    void search_showsPersonalTasksOnly_andTheTeamFilterShowsTheBoard() {
        taskService.create(personal("Mine"), member.getId());
        UUID sharedId = taskService.create(teamTask("Shared"), leader.getId()).id();
        UUID otherTeam = teamService.create(new CreateTeamRequest("Other", null), outsider.getId()).id();
        taskService.create(new CreateTaskRequest("Not for me", null, null, null, otherTeam), outsider.getId());

        taskService.assign(sharedId, member.getId(), leader.getId());

        assertThat(titles(taskService.search(null, null, null, FIRST_100, member.getId()))).containsExactly("Mine");
        assertThat(titles(taskService.search(null, null, teamId, FIRST_100, member.getId()))).containsExactly("Shared");
        assertThat(taskService.search(null, null, otherTeam, FIRST_100, member.getId()).content())
                .as("a team that is not mine").isEmpty();
    }

    @Test
    void anyMemberCanChangeATeamTask() {
        TaskResponse task = taskService.create(teamTask("Shared"), leader.getId());

        assertThat(taskService.changeStatus(task.id(), TaskStatus.IN_PROGRESS, member.getId()).status()).isEqualTo(TaskStatus.IN_PROGRESS);
        TaskResponse updated = taskService.update(task.id(), new UpdateTaskRequest(taskService.get(task.id(), member.getId()).version(),
                "Renamed by a member", null, TaskStatus.IN_PROGRESS, TaskPriority.HIGH, null), member.getId());
        assertThat(updated.title()).isEqualTo("Renamed by a member");
    }

    @Test
    void assign_toTheOwnerOrAMember_works_toAnOutsider_isABadRequest() {
        UUID id = taskService.create(teamTask("Shared"), leader.getId()).id();

        assertThat(taskService.assign(id, member.getId(), leader.getId()).assignee().id()).isEqualTo(member.getId());
        assertThat(taskService.assign(id, leader.getId(), member.getId()).assignee().id()).isEqualTo(leader.getId());
        assertThatThrownBy(() -> taskService.assign(id, outsider.getId(), leader.getId())).isInstanceOf(BadRequestException.class);
        assertThat(taskService.get(id, leader.getId()).assignee().id()).as("unchanged").isEqualTo(leader.getId());
    }

    @Test
    void assign_toTheOwnerWhoLeftTheTeam_isABadRequest() {
        UUID id = taskService.create(teamTask("Member's"), member.getId()).id();
        teamService.leave(teamId, member.getId());

        assertThatThrownBy(() -> taskService.assign(id, member.getId(), leader.getId())).isInstanceOf(BadRequestException.class);
        assertThat(taskService.get(id, leader.getId()).assignee()).isNull();
    }

    @Test
    void aPersonalTask_canOnlyBeAssignedToItsOwner() {
        UUID id = taskService.create(personal("Mine"), leader.getId()).id();

        assertThat(taskService.assign(id, leader.getId(), leader.getId()).assignee().id()).isEqualTo(leader.getId());
        assertThatThrownBy(() -> taskService.assign(id, member.getId(), leader.getId())).isInstanceOf(BadRequestException.class);
    }

    @Test
    void anOutsider_cannotAssignATeamTask() {
        UUID id = taskService.create(teamTask("Shared"), leader.getId()).id();

        assertThatThrownBy(() -> taskService.assign(id, outsider.getId(), outsider.getId())).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void delete_isForTheOwnerAndTheLeader_otherMembersGetA403_outsidersA404() {
        UUID byMember = taskService.create(teamTask("Member's"), member.getId()).id();
        UUID byLeader = taskService.create(teamTask("Leader's"), leader.getId()).id();

        assertThatThrownBy(() -> taskService.delete(byLeader, member.getId())).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> taskService.delete(byLeader, outsider.getId())).isInstanceOf(ResourceNotFoundException.class);
        taskService.delete(byMember, leader.getId());
        taskService.delete(byLeader, leader.getId());

        assertThat(taskService.search(null, null, null, FIRST_100, leader.getId()).content()).isEmpty();
    }

    @Test
    void theOwnerCanDeleteTheirOwnTeamTask() {
        UUID byMember = taskService.create(teamTask("Member's"), member.getId()).id();

        taskService.delete(byMember, member.getId());

        assertThatThrownBy(() -> taskService.get(byMember, member.getId())).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void list_withoutTeamId_hidesDoneTasks_butTheBoardAndTheHistoryKeepThem() {
        UUID doneId = taskService.create(personal("Done one"), member.getId()).id();
        taskService.create(personal("Open one"), member.getId());
        UUID teamDone = taskService.create(teamTask("Team done"), member.getId()).id();
        taskService.complete(doneId, member.getId());
        taskService.complete(teamDone, member.getId());

        assertThat(titles(taskService.search(null, null, null, FIRST_100, member.getId()))).containsExactly("Open one");
        assertThat(taskService.search(TaskStatus.DONE, null, null, FIRST_100, member.getId()).content())
                .as("a status=DONE filter gives an empty page, not a 400").isEmpty();
        assertThat(titles(taskService.search(TaskStatus.DONE, null, teamId, FIRST_100, member.getId())))
                .as("the board still shows done tasks").containsExactly("Team done");
        assertThat(titles(taskService.history(HistoryScope.ALL, FIRST_100, member.getId())))
                .containsExactlyInAnyOrder("Done one", "Team done");
    }

    @Test
    void list_withoutTeamId_hidesTeamTasksOfOthersAndOfNobody_butTheBoardShowsThem() {
        UUID byLeader = taskService.create(teamTask("Leader's"), leader.getId()).id();
        User ghost = user("Ghost");
        inviteService.join(inviteService.create(teamId, leader.getId()).token(), ghost.getId());
        taskService.create(teamTask("Nobody's"), ghost.getId());
        teamService.leave(teamId, ghost.getId());
        taskService.create(teamTask("Mine"), member.getId());

        assertThat(taskService.search(null, null, null, FIRST_100, member.getId()).content())
                .as("no team task is in the list, not even one assigned to me").isEmpty();
        assertThat(titles(taskService.search(null, null, teamId, FIRST_100, member.getId())))
                .containsExactlyInAnyOrder("Leader's", "Nobody's", "Mine");
        assertThat(taskService.get(byLeader, member.getId()).title()).isEqualTo("Leader's");
    }

    @Test
    void history_andItsScope_showMyFinishedTasksOnly() {
        UUID personal = taskService.create(personal("Mine"), member.getId()).id();
        UUID mineInTeam = taskService.create(teamTask("Team mine"), member.getId()).id();
        UUID others = taskService.create(teamTask("Team theirs"), leader.getId()).id();
        taskService.complete(personal, member.getId());
        taskService.complete(mineInTeam, member.getId());
        taskService.complete(others, leader.getId());

        assertThat(titles(taskService.history(HistoryScope.ALL, FIRST_100, member.getId())))
                .containsExactlyInAnyOrder("Mine", "Team mine");
        assertThat(titles(taskService.history(HistoryScope.PERSONAL, FIRST_100, member.getId()))).containsExactly("Mine");
        assertThat(titles(taskService.history(HistoryScope.TEAM, FIRST_100, member.getId()))).containsExactly("Team mine");
    }

    @Test
    void history_dropsTeamTasksOfAUserWhoLeft() {
        UUID mineInTeam = taskService.create(teamTask("Team mine"), member.getId()).id();
        taskService.complete(mineInTeam, member.getId());
        teamService.leave(teamId, member.getId());

        assertThat(taskService.history(HistoryScope.ALL, FIRST_100, member.getId()).content()).isEmpty();
    }

    @Test
    void historyScope_parsesAnyCase_andRejectsUnknownValues() {
        assertThat(HistoryScope.parse(null)).isEqualTo(HistoryScope.ALL);
        assertThat(HistoryScope.parse("Team")).isEqualTo(HistoryScope.TEAM);
        assertThatThrownBy(() -> HistoryScope.parse("mine")).isInstanceOf(BadRequestException.class);
    }

    @Test
    void whenAMemberLeaves_theirAssignedTasksStayOnTheBoard_withoutAnAssignee_andAVersionBump() {
        UUID id = taskService.create(teamTask("Shared"), leader.getId()).id();
        taskService.assign(id, member.getId(), leader.getId());
        long before = taskService.get(id, leader.getId()).version();

        teamService.leave(teamId, member.getId());

        TaskResponse after = taskService.get(id, leader.getId());
        assertThat(after.assignee()).isNull();
        assertThat(after.version()).isGreaterThan(before);
        assertThatThrownBy(() -> taskService.get(id, member.getId())).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void whenAMemberIsRemoved_theirAssignedTasksBecomeUnassigned_butOtherTasksAreUntouched() {
        UUID theirs = taskService.create(teamTask("Theirs"), leader.getId()).id();
        UUID mine = taskService.create(teamTask("Mine"), leader.getId()).id();
        UUID personal = taskService.create(personal("Personal"), member.getId()).id();
        taskService.assign(theirs, member.getId(), leader.getId());

        teamService.removeMember(teamId, member.getId(), leader.getId());

        assertThat(taskService.get(theirs, leader.getId()).assignee()).isNull();
        assertThat(taskService.get(mine, leader.getId()).assignee().id()).isEqualTo(leader.getId());
        assertThat(taskService.get(personal, member.getId()).assignee().id()).as("a personal task of the leaver").isEqualTo(member.getId());
    }

    @Test
    void theOwnerWhoLeft_nolongerSeesTheirTeamTask_butTheirPersonalTasksStay() {
        UUID shared = taskService.create(teamTask("Shared"), member.getId()).id();
        UUID personal = taskService.create(personal("Mine"), member.getId()).id();

        teamService.leave(teamId, member.getId());

        assertThatThrownBy(() -> taskService.get(shared, member.getId())).isInstanceOf(ResourceNotFoundException.class);
        assertThat(taskService.get(personal, member.getId()).title()).isEqualTo("Mine");
        assertThat(taskService.get(shared, leader.getId()).title()).isEqualTo("Shared");
    }

    @Test
    void whenTheTeamIsDeleted_itsTasksAreHiddenFromEveryone() {
        UUID id = taskService.create(teamTask("Shared"), leader.getId()).id();

        teamService.delete(teamId, leader.getId());

        assertThatThrownBy(() -> taskService.get(id, leader.getId())).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> taskService.get(id, member.getId())).isInstanceOf(ResourceNotFoundException.class);
        assertThat(taskService.search(null, null, null, FIRST_100, member.getId()).content()).isEmpty();
    }

    private CreateTaskRequest teamTask(String title) {
        return new CreateTaskRequest(title, null, null, null, teamId);
    }

    private static CreateTaskRequest personal(String title) {
        return new CreateTaskRequest(title, null, null, null, null);
    }

    private static List<String> titles(PageResponse<TaskResponse> page) {
        return page.content().stream().map(TaskResponse::title).toList();
    }

    private User user(String name) {
        User user = new User();
        user.setEmail(UUID.randomUUID() + "@example.com");
        user.setFullName(name);
        return userRepository.save(user);
    }
}
