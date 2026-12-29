package com.aiman.ingat_lah.task;

import com.aiman.ingat_lah.common.PageResponse;
import com.aiman.ingat_lah.common.exception.BadRequestException;
import com.aiman.ingat_lah.common.exception.ConflictException;
import com.aiman.ingat_lah.common.exception.ForbiddenException;
import com.aiman.ingat_lah.common.exception.ResourceNotFoundException;
import com.aiman.ingat_lah.common.exception.UnauthorizedException;
import com.aiman.ingat_lah.team.TeamMember;
import com.aiman.ingat_lah.team.TeamMemberRepository;
import com.aiman.ingat_lah.team.TeamRepository;
import com.aiman.ingat_lah.user.User;
import com.aiman.ingat_lah.user.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.UnaryOperator;

@Slf4j
@Service
@RequiredArgsConstructor
public class TaskServiceImpl implements TaskService {

    private static final String TASK_NOT_FOUND_MSG = "Task not found";
    private static final String TEAM_NOT_FOUND_MSG = "Team not found";

    private final TaskRepository taskRepository;
    private final UserRepository userRepository;
    private final TeamRepository teamRepository;
    private final TeamMemberRepository memberRepository;
    private final TaskHistoryRecorder historyRecorder;
    private final TaskHistoryRepository historyRepository;
    private final TaskMapper taskMapper;
    private final Clock clock;

    @Override
    @Transactional
    public TaskResponse create(CreateTaskRequest request, UUID userId) {
        User owner = userRepository.findById(userId)
                .orElseThrow(() -> new UnauthorizedException("User no longer exists"));

        if (request.teamId() != null) {
            lockTeam(request.teamId(), TEAM_NOT_FOUND_MSG);
            memberRepository.findMembership(request.teamId(), userId)
                    .orElseThrow(() -> new ResourceNotFoundException(TEAM_NOT_FOUND_MSG));
        }

        Task task = new Task();
        taskMapper.applyCreate(request, task);
        task.setOwner(owner);
        task.setAssignee(owner);
        Task saved = taskRepository.saveAndFlush(task);
        historyRecorder.created(saved, userId, Instant.now(clock));

        log.info("User {} created task {}", userId, saved.getId());
        return taskMapper.toResponse(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<TaskResponse> search(
            TaskStatus status, TaskPriority priority, UUID teamId, Pageable pageable, UUID userId
    ) {
        Specification<Task> specification = TaskSpecifications.visibleTo(userId)
                .and(teamId == null
                        ? TaskSpecifications.isPersonal().and(TaskSpecifications.notDone())
                        : TaskSpecifications.inTeam(teamId))
                .and(TaskSpecifications.hasStatus(status))
                .and(TaskSpecifications.hasPriority(priority));

        return page(specification, pageable, TaskSortPolicy::toEntitySort);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<TaskResponse> history(HistoryScope scope, Pageable pageable, UUID userId) {
        Specification<Task> specification = TaskSpecifications.visibleTo(userId)
                .and(TaskSpecifications.myWork(userId))
                .and(switch (scope) {
                    case ALL -> Specification.<Task>unrestricted();
                    case PERSONAL -> TaskSpecifications.isPersonal();
                    case TEAM -> TaskSpecifications.isTeamTask();
                })
                .and(TaskSpecifications.hasStatus(TaskStatus.DONE));

        return page(specification, pageable, TaskSortPolicy::toHistoryEntitySort);
    }

    @Override
    @Transactional(readOnly = true)
    public TaskResponse get(UUID taskId, UUID userId) {
        return taskMapper.toResponse(findAccessibleTask(taskId, userId));
    }

    @Override
    @Transactional
    public TaskResponse update(UUID taskId, UpdateTaskRequest request, UUID userId) {
        Task task = findAccessibleTask(taskId, userId);
        if (request.version() != task.getVersion()) {
            throw new ConflictException("The task was changed since you loaded it. Reload it and try again");
        }

        requireStatusAllowed(task, request.status());
        TaskHistoryRecorder.Snapshot before = historyRecorder.snapshot(task);
        TaskStatus oldStatus = task.getStatus();
        Instant now = Instant.now(clock);

        taskMapper.applyUpdate(request, task);
        task.changeStatus(request.status(), now);
        historyRecorder.updated(task, before, userId, now);
        historyRecorder.statusChanged(task, oldStatus, task.getStatus(), userId, now);
        taskRepository.flush();

        log.info("User {} updated task {}", userId, taskId);
        return taskMapper.toResponse(task);
    }

    @Override
    @Transactional
    public TaskResponse changeStatus(UUID taskId, TaskStatus status, UUID userId) {
        Task task = findAccessibleTask(taskId, userId);
        if (task.getStatus() == status) {
            return taskMapper.toResponse(task);
        }

        requireStatusAllowed(task, status);
        TaskStatus oldStatus = task.getStatus();
        Instant now = Instant.now(clock);
        task.changeStatus(status, now);
        historyRecorder.statusChanged(task, oldStatus, status, userId, now);
        taskRepository.flush();

        log.info("User {} set task {} to {}", userId, taskId, status);
        return taskMapper.toResponse(task);
    }

    /** IN_REVIEW is for team tasks only. The database refuses it on a personal task too (ck_tasks_in_review_team). */
    private static void requireStatusAllowed(Task task, TaskStatus status) {
        if (status == TaskStatus.IN_REVIEW && task.getTeamId() == null) {
            throw new BadRequestException("IN_REVIEW is only for team tasks");
        }
    }

    @Override
    @Transactional
    public TaskResponse assign(UUID taskId, UUID assigneeId, UUID userId) {
        Task task = findAccessibleTask(taskId, userId);
        if (task.getAssignee() != null && task.getAssignee().getId().equals(assigneeId)) {
            return taskMapper.toResponse(task);
        }

        if (task.getTeamId() != null) {
            lockTeam(task.getTeamId(), TASK_NOT_FOUND_MSG);
        }
        User assignee = findAssignee(task, assigneeId);
        UUID previousAssignee = task.getAssignee() == null ? null : task.getAssignee().getId();
        task.setAssignee(assignee);
        historyRecorder.assigned(task, previousAssignee, assigneeId, userId, Instant.now(clock));
        taskRepository.flush();

        log.info("User {} assigned task {} to {}", userId, taskId, assigneeId);
        return taskMapper.toResponse(task);
    }

    @Override
    @Transactional(readOnly = true)
    public TaskTimelineResponse timeline(UUID taskId, UUID userId) {
        Task task = findAccessibleTask(taskId, userId);
        if (task.getTeamId() == null) {
            throw new ResourceNotFoundException(TASK_NOT_FOUND_MSG);
        }
        List<TaskHistory> rows = historyRepository.findTimeline(taskId);
        return new TaskTimelineResponse(
                rows.stream().map(taskMapper::toEntry).toList(),
                TimelineCalculator.calculate(rows, task.getDueDate()));
    }

    @Override
    @Transactional
    public TaskResponse complete(UUID taskId, UUID userId) {
        return changeStatus(taskId, TaskStatus.DONE, userId);
    }

    @Override
    @Transactional
    public void delete(UUID taskId, UUID userId) {
        Task task = findAccessibleTask(taskId, userId);
        requireMayDelete(task, userId);

        Instant now = Instant.now(clock);
        task.markDeleted(now);
        historyRecorder.deleted(task, userId, now);

        log.info("User {} deleted task {}", userId, taskId);
    }

    private PageResponse<TaskResponse> page(
            Specification<Task> specification, Pageable pageable, UnaryOperator<Sort> sortPolicy
    ) {
        // Spring caps the size but not the page number. An offset past Integer.MAX_VALUE cannot be queried (it would be a 500).
        if ((long) pageable.getPageNumber() * pageable.getPageSize() > Integer.MAX_VALUE) {
            throw new BadRequestException("Page number is too large");
        }
        Pageable sorted = PageRequest.of(
                pageable.getPageNumber(), pageable.getPageSize(), sortPolicy.apply(pageable.getSort()));

        return PageResponse.of(taskRepository.findAll(specification, sorted).map(taskMapper::toResponse));
    }

    /**
     * The single access check for tasks: the same rule as the list ({@link TaskSpecifications#visibleTo}). A personal task is
     * for its owner, a team task for every current member of its team.
     * <p>
     * Not found, not yours, and deleted all give the same 404, so callers cannot probe which task ids exist.
     */
    private Task findAccessibleTask(UUID taskId, UUID userId) {
        return taskRepository.findOne(TaskSpecifications.visibleTo(userId).and(TaskSpecifications.hasId(taskId)))
                .orElseThrow(() -> new ResourceNotFoundException(TASK_NOT_FOUND_MSG));
    }

    /**
     * Any member can change a team task, but only its owner or the team leader can delete it. This is a 403 and not a 404,
     * because the member can already see the task.
     */
    private void requireMayDelete(Task task, UUID userId) {
        if (task.getTeamId() == null || task.getOwner().getId().equals(userId)) {
            return;
        }
        boolean leader = memberRepository.findMembership(task.getTeamId(), userId).map(TeamMember::isLeader).orElse(false);
        if (!leader) {
            throw new ForbiddenException("Only the task owner or the team leader can delete a team task");
        }
    }

    /**
     * Whoever adds to a team's board or assigns its tasks locks the team row first, like every change to its members. A
     * member who is being removed holds the same lock, so this waits for the removal and then sees that they are gone.
     */
    private void lockTeam(UUID teamId, String notFoundMessage) {
        teamRepository.findByIdForUpdate(teamId).orElseThrow(() -> new ResourceNotFoundException(notFoundMessage));
    }

    /** A team task: a current member, even if it is the owner who left. A personal task: its owner. Anything else is a 400. */
    private User findAssignee(Task task, UUID assigneeId) {
        if (task.getTeamId() == null) {
            if (!assigneeId.equals(task.getOwner().getId())) {
                throw new BadRequestException("A personal task is always assigned to its owner");
            }
            return task.getOwner();
        }
        return memberRepository.findMembership(task.getTeamId(), assigneeId)
                .map(TeamMember::getUser)
                .orElseThrow(() -> new BadRequestException("The assignee must be a member of the team"));
    }
}
