package com.aiman.ingat_lah.task;

import java.util.UUID;

/**
 * All methods take the current user's id from the JWT. A task the user may not access, or a deleted task,
 * is reported as not found (404) so its existence is not leaked.
 */
public interface TaskService {

    TaskResponse create(CreateTaskRequest request, UUID userId);

    TaskResponse get(UUID taskId, UUID userId);

    TaskResponse update(UUID taskId, UpdateTaskRequest request, UUID userId);

    /** Idempotent: completing a task that is already DONE returns it unchanged. */
    TaskResponse complete(UUID taskId, UUID userId);

    /** Soft delete. */
    void delete(UUID taskId, UUID userId);
}
