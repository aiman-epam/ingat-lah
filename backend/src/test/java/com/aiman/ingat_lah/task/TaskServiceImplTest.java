package com.aiman.ingat_lah.task;

import com.aiman.ingat_lah.common.exception.BadRequestException;
import com.aiman.ingat_lah.common.exception.ConflictException;
import com.aiman.ingat_lah.common.exception.ForbiddenException;
import com.aiman.ingat_lah.common.exception.ResourceNotFoundException;
import com.aiman.ingat_lah.team.Team;
import com.aiman.ingat_lah.team.TeamMember;
import com.aiman.ingat_lah.team.TeamMemberRepository;
import com.aiman.ingat_lah.team.TeamRepository;
import com.aiman.ingat_lah.team.TeamRole;
import com.aiman.ingat_lah.user.User;
import com.aiman.ingat_lah.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TaskServiceImplTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-24T08:00:00Z"), ZoneOffset.UTC);

    @Mock
    private TaskRepository taskRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private TeamMemberRepository memberRepository;

    @Mock
    private TeamRepository teamRepository;

    @Mock
    private TaskHistoryRecorder historyRecorder;

    @Mock
    private TaskHistoryRepository historyRepository;

    private TaskServiceImpl taskService;

    private User owner;

    @BeforeEach
    void setUp() {
        taskService = new TaskServiceImpl(taskRepository, userRepository, teamRepository, memberRepository, historyRecorder, historyRepository, new TaskMapperImpl(), CLOCK);
        owner = user("Aiman");
    }

    @Test
    void create_appliesDefaultsAndAssignsTheOwner() {
        when(userRepository.findById(owner.getId())).thenReturn(Optional.of(owner));
        when(taskRepository.saveAndFlush(any(Task.class))).thenAnswer(invocation -> invocation.getArgument(0));

        TaskResponse response = taskService.create(new CreateTaskRequest("Buy milk", null, null, null, null), owner.getId());

        assertThat(response.title()).isEqualTo("Buy milk");
        assertThat(response.status()).isEqualTo(TaskStatus.TODO);
        assertThat(response.priority()).isEqualTo(TaskPriority.MEDIUM);
        assertThat(response.owner().id()).isEqualTo(owner.getId());
        assertThat(response.assignee().id()).isEqualTo(owner.getId());
        assertThat(response.completedAt()).isNull();
    }

    @Test
    void create_keepsAGivenPriority() {
        when(userRepository.findById(owner.getId())).thenReturn(Optional.of(owner));
        when(taskRepository.saveAndFlush(any(Task.class))).thenAnswer(invocation -> invocation.getArgument(0));

        TaskResponse response = taskService.create(
                new CreateTaskRequest("Pay rent", null, TaskPriority.HIGH, null, null), owner.getId());

        assertThat(response.priority()).isEqualTo(TaskPriority.HIGH);
    }

    @Test
    void update_replacesFieldsAndClearsOmittedOptionalOnes() {
        Task task = existingTask();
        task.setDescription("old description");
        task.setDueDate(LocalDate.of(2026, 12, 31));
        givenAccessible(task);

        TaskResponse response = taskService.update(task.getId(),
                new UpdateTaskRequest(0L, "New title", null, TaskStatus.IN_PROGRESS, TaskPriority.LOW, null),
                owner.getId());

        assertThat(response.title()).isEqualTo("New title");
        assertThat(response.description()).isNull();
        assertThat(response.dueDate()).isNull();
        assertThat(response.status()).isEqualTo(TaskStatus.IN_PROGRESS);
        assertThat(response.priority()).isEqualTo(TaskPriority.LOW);
    }

    @Test
    void update_fromAStaleVersion_isRejectedAndChangesNothing() {
        Task task = existingTask();
        givenAccessible(task);
        UpdateTaskRequest stale = new UpdateTaskRequest(task.getVersion() - 1, "Overwrite", null,
                TaskStatus.DONE, TaskPriority.HIGH, null);

        assertThatThrownBy(() -> taskService.update(task.getId(), stale, owner.getId()))
                .isInstanceOf(ConflictException.class);

        assertThat(task.getTitle()).isNotEqualTo("Overwrite");
        assertThat(task.getStatus()).isNotEqualTo(TaskStatus.DONE);
    }

    @Test
    void update_toDoneSetsCompletedAt_andLeavingDoneClearsIt() {
        Task task = existingTask();
        givenAccessible(task);

        TaskResponse done = taskService.update(task.getId(), update(TaskStatus.DONE), owner.getId());
        assertThat(done.completedAt()).isNotNull();

        TaskResponse reopened = taskService.update(task.getId(), update(TaskStatus.TODO), owner.getId());
        assertThat(reopened.completedAt()).isNull();
    }

    @Test
    void complete_setsStatusDoneAndCompletedAt() {
        Task task = existingTask();
        givenAccessible(task);

        TaskResponse response = taskService.complete(task.getId(), owner.getId());

        assertThat(response.status()).isEqualTo(TaskStatus.DONE);
        assertThat(response.completedAt()).isEqualTo(CLOCK.instant());
    }

    @Test
    void complete_isIdempotent() {
        Task task = existingTask();
        Instant firstCompletion = Instant.parse("2026-12-01T10:00:00Z");
        task.changeStatus(TaskStatus.DONE, firstCompletion);
        givenAccessible(task);

        TaskResponse response = taskService.complete(task.getId(), owner.getId());

        assertThat(response.status()).isEqualTo(TaskStatus.DONE);
        assertThat(response.completedAt()).isEqualTo(firstCompletion);
        verify(taskRepository, never()).flush();
    }

    @Test
    void changeStatus_movesThroughEveryStatus_andCompletedAtFollows() {
        Task task = existingTask();
        givenAccessible(task);

        TaskResponse started = taskService.changeStatus(task.getId(), TaskStatus.IN_PROGRESS, owner.getId());
        assertThat(started.status()).isEqualTo(TaskStatus.IN_PROGRESS);
        assertThat(started.completedAt()).isNull();

        TaskResponse done = taskService.changeStatus(task.getId(), TaskStatus.DONE, owner.getId());
        assertThat(done.status()).isEqualTo(TaskStatus.DONE);
        assertThat(done.completedAt()).isNotNull();

        TaskResponse reopened = taskService.changeStatus(task.getId(), TaskStatus.IN_PROGRESS, owner.getId());
        assertThat(reopened.status()).isEqualTo(TaskStatus.IN_PROGRESS);
        assertThat(reopened.completedAt()).isNull();

        TaskResponse backToTodo = taskService.changeStatus(task.getId(), TaskStatus.TODO, owner.getId());
        assertThat(backToTodo.status()).isEqualTo(TaskStatus.TODO);
    }

    @Test
    void changeStatus_toTheStatusItAlreadyHas_changesNothing() {
        Task task = existingTask();
        task.changeStatus(TaskStatus.IN_PROGRESS, Instant.parse("2026-12-01T10:00:00Z"));
        givenAccessible(task);

        TaskResponse response = taskService.changeStatus(task.getId(), TaskStatus.IN_PROGRESS, owner.getId());

        assertThat(response.status()).isEqualTo(TaskStatus.IN_PROGRESS);
        verify(taskRepository, never()).flush();
    }

    @Test
    void changeStatus_leavesEveryOtherFieldAlone() {
        Task task = existingTask();
        task.setDescription("Keep this");
        task.setPriority(TaskPriority.HIGH);
        task.setDueDate(LocalDate.parse("2026-12-31"));
        givenAccessible(task);

        TaskResponse response = taskService.changeStatus(task.getId(), TaskStatus.DONE, owner.getId());

        assertThat(response.title()).isEqualTo("Existing");
        assertThat(response.description()).isEqualTo("Keep this");
        assertThat(response.priority()).isEqualTo(TaskPriority.HIGH);
        assertThat(response.dueDate()).isEqualTo(LocalDate.parse("2026-12-31"));
    }

    @Test
    void delete_softDeletesTheTask() {
        Task task = existingTask();
        givenAccessible(task);

        taskService.delete(task.getId(), owner.getId());

        assertThat(task.getDeletedAt()).isEqualTo(CLOCK.instant());
        verify(taskRepository, never()).delete(any(Task.class));
    }

    @Test
    void anotherUsersTask_isNotFoundForEveryOperation() {
        UUID taskId = UUID.randomUUID();
        UUID otherUserId = user("Mallory").getId();
        when(taskRepository.findOne(anySpecification())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> taskService.get(taskId, otherUserId))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Task not found");
        assertThatThrownBy(() -> taskService.update(taskId, update(TaskStatus.DONE), otherUserId))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> taskService.changeStatus(taskId, TaskStatus.DONE, otherUserId))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> taskService.complete(taskId, otherUserId))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> taskService.delete(taskId, otherUserId))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void create_forATeamTheUserDoesNotBelongTo_isNotFound_andSavesNothing() {
        UUID teamId = UUID.randomUUID();
        when(userRepository.findById(owner.getId())).thenReturn(Optional.of(owner));
        when(teamRepository.findByIdForUpdate(teamId)).thenReturn(Optional.of(new Team()));
        when(memberRepository.findMembership(teamId, owner.getId())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> taskService.create(new CreateTaskRequest("Sneaky", null, null, null, teamId), owner.getId()))
                .isInstanceOf(ResourceNotFoundException.class);
        verify(taskRepository, never()).saveAndFlush(any());
    }

    @Test
    void assign_aPersonalTaskToSomeoneElse_isABadRequest() {
        Task task = existingTask();
        givenAccessible(task);

        assertThatThrownBy(() -> taskService.assign(task.getId(), UUID.randomUUID(), owner.getId()))
                .isInstanceOf(BadRequestException.class);
        assertThat(task.getAssignee()).isSameAs(owner);
    }

    @Test
    void assign_aTeamTaskToItsOwnerWhoLeftTheTeam_isABadRequest() {
        Task task = existingTask();
        task.setTeamId(UUID.randomUUID());
        task.setAssignee(null);
        givenAccessible(task);
        when(teamRepository.findByIdForUpdate(task.getTeamId())).thenReturn(Optional.of(new Team()));
        when(memberRepository.findMembership(task.getTeamId(), owner.getId())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> taskService.assign(task.getId(), owner.getId(), owner.getId()))
                .isInstanceOf(BadRequestException.class);
        assertThat(task.getAssignee()).isNull();
    }

    @Test
    void assign_aTeamTask_locksTheTeamBeforeCheckingTheMembership() {
        Task task = existingTask();
        task.setTeamId(UUID.randomUUID());
        givenAccessible(task);
        User member = user("Member");
        when(teamRepository.findByIdForUpdate(task.getTeamId())).thenReturn(Optional.of(new Team()));
        when(memberRepository.findMembership(task.getTeamId(), member.getId()))
                .thenReturn(Optional.of(TeamMember.of(new Team(), member, TeamRole.MEMBER)));

        taskService.assign(task.getId(), member.getId(), owner.getId());

        org.mockito.InOrder order = org.mockito.Mockito.inOrder(teamRepository, memberRepository);
        order.verify(teamRepository).findByIdForUpdate(task.getTeamId());
        order.verify(memberRepository).findMembership(task.getTeamId(), member.getId());
    }

    @Test
    void assign_aTeamTaskToANonMember_isABadRequest() {
        Task task = existingTask();
        task.setTeamId(UUID.randomUUID());
        givenAccessible(task);
        UUID outsider = UUID.randomUUID();
        when(teamRepository.findByIdForUpdate(task.getTeamId())).thenReturn(Optional.of(new Team()));
        when(memberRepository.findMembership(task.getTeamId(), outsider)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> taskService.assign(task.getId(), outsider, owner.getId()))
                .isInstanceOf(BadRequestException.class);
        assertThat(task.getAssignee()).isSameAs(owner);
    }

    @Test
    void delete_ofATeamTaskByAMemberWhoIsNotTheOwnerOrLeader_isForbidden_andTheTaskStays() {
        Task task = existingTask();
        task.setTeamId(UUID.randomUUID());
        givenAccessible(task);
        User other = user("Other");
        TeamMember membership = TeamMember.of(new Team(), other, TeamRole.MEMBER);
        when(memberRepository.findMembership(task.getTeamId(), other.getId())).thenReturn(Optional.of(membership));

        assertThatThrownBy(() -> taskService.delete(task.getId(), other.getId())).isInstanceOf(ForbiddenException.class);
        assertThat(task.getDeletedAt()).isNull();
    }

    @Test
    void delete_ofATeamTaskByTheLeader_works() {
        Task task = existingTask();
        task.setTeamId(UUID.randomUUID());
        givenAccessible(task);
        User leader = user("Leader");
        when(memberRepository.findMembership(task.getTeamId(), leader.getId()))
                .thenReturn(Optional.of(TeamMember.of(new Team(), leader, TeamRole.LEADER)));

        taskService.delete(task.getId(), leader.getId());

        assertThat(task.getDeletedAt()).isNotNull();
    }

    @SuppressWarnings("unchecked")
    private static org.springframework.data.jpa.domain.Specification<Task> anySpecification() {
        return org.mockito.ArgumentMatchers.any(org.springframework.data.jpa.domain.Specification.class);
    }

    private void givenAccessible(Task task) {
        when(taskRepository.findOne(anySpecification())).thenReturn(Optional.of(task));
    }

    private Task existingTask() {
        Task task = new Task();
        task.setTitle("Existing");
        task.setOwner(owner);
        task.setAssignee(owner);
        return task;
    }

    private static UpdateTaskRequest update(TaskStatus status) {
        return new UpdateTaskRequest(0L, "Title", null, status, TaskPriority.MEDIUM, null);
    }

    private static User user(String name) {
        User user = new User();
        user.setFullName(name);
        user.setEmail(name.toLowerCase() + "@example.com");
        return user;
    }
}
