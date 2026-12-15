package com.aiman.ingat_lah.task;

import com.aiman.ingat_lah.common.PageResponse;
import org.springframework.data.domain.Pageable;

import java.util.UUID;

/**
 * All methods take the current user's id from the JWT. A task the user may not access, or a deleted task,
 * is reported as not found (404) so its existence is not leaked.
 */
public interface TaskService {

    TaskResponse create(CreateTaskRequest request, UUID userId);

    /**
     * The user's tasks, filtered, sorted and paged. A null filter means "any". Sorting is limited to the fields in
     * {@link TaskSortPolicy}; anything else is a {@link com.aiman.ingat_lah.common.exception.BadRequestException}.
     */
    PageResponse<TaskResponse> search(TaskStatus status, TaskPriority priority, Pageable pageable, UUID userId);

    /**
     * The user's finished tasks (status DONE), most recently finished first unless the client sorts. Same paging and sort
     * rules as {@link #search}. A task that is reopened or deleted is not in it.
     */
    PageResponse<TaskResponse> history(Pageable pageable, UUID userId);

    TaskResponse get(UUID taskId, UUID userId);

    TaskResponse update(UUID taskId, UpdateTaskRequest request, UUID userId);

    /**
     * Sets the status. DONE sets {@code completedAt} and leaving DONE clears it. Idempotent: asking for the status the
     * task already has returns it unchanged.
     */
    TaskResponse changeStatus(UUID taskId, TaskStatus status, UUID userId);

    /** Idempotent: completing a task that is already DONE returns it unchanged. */
    TaskResponse complete(UUID taskId, UUID userId);

    /** Soft delete. */
    void delete(UUID taskId, UUID userId);
}
