package com.aiman.ingat_lah.task;

import com.aiman.ingat_lah.common.PageResponse;
import com.aiman.ingat_lah.common.exception.BadRequestException;
import com.aiman.ingat_lah.common.exception.ConflictException;
import com.aiman.ingat_lah.common.exception.ResourceNotFoundException;
import com.aiman.ingat_lah.common.exception.UnauthorizedException;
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

import java.time.Instant;
import java.util.UUID;
import java.util.function.UnaryOperator;

@Slf4j
@Service
@RequiredArgsConstructor
public class TaskServiceImpl implements TaskService {

    private static final String TASK_NOT_FOUND_MSG = "Task not found";

    private final TaskRepository taskRepository;
    private final UserRepository userRepository;
    private final TaskMapper taskMapper;

    @Override
    @Transactional
    public TaskResponse create(CreateTaskRequest request, UUID userId) {
        User owner = userRepository.findById(userId)
                .orElseThrow(() -> new UnauthorizedException("User no longer exists"));

        Task task = new Task();
        taskMapper.applyCreate(request, task);
        task.setOwner(owner);
        task.setAssignee(owner);
        Task saved = taskRepository.saveAndFlush(task);

        log.info("User {} created task {}", userId, saved.getId());
        return taskMapper.toResponse(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<TaskResponse> search(
            TaskStatus status, TaskPriority priority, Pageable pageable, UUID userId
    ) {
        Specification<Task> specification = TaskSpecifications.visibleTo(userId)
                .and(TaskSpecifications.hasStatus(status))
                .and(TaskSpecifications.hasPriority(priority));

        return page(specification, pageable, TaskSortPolicy::toEntitySort);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<TaskResponse> history(Pageable pageable, UUID userId) {
        Specification<Task> specification = TaskSpecifications.visibleTo(userId)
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

        taskMapper.applyUpdate(request, task);
        task.changeStatus(request.status(), Instant.now());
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

        task.changeStatus(status, Instant.now());
        taskRepository.flush();

        log.info("User {} set task {} to {}", userId, taskId, status);
        return taskMapper.toResponse(task);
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

        task.markDeleted(Instant.now());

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
     * The single access check for tasks. Personal mode: only the owner. When teams arrive, this is the one
     * place that changes (e.g. "owner, or member of the task's team").
     * <p>
     * Not found, not yours, and deleted all give the same 404, so callers cannot probe which task ids exist.
     */
    private Task findAccessibleTask(UUID taskId, UUID userId) {
        return taskRepository.findByIdAndOwnerId(taskId, userId)
                .orElseThrow(() -> new ResourceNotFoundException(TASK_NOT_FOUND_MSG));
    }
}
