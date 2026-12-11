package com.aiman.ingat_lah.task;

import org.springframework.data.jpa.domain.Specification;

import java.util.UUID;

/**
 * The building blocks of the task list query. Combine them with {@code and(...)}.
 * Deleted tasks never match: {@code @SQLRestriction} on {@link Task} applies to every query.
 */
final class TaskSpecifications {

    private TaskSpecifications() {
    }

    /**
     * The one place that says which tasks a user can see in a list: in personal mode, the tasks they own.
     * Team mode (#8) will extend this method, so no other code may compare {@code owner} with the user.
     * (Single-task access has the same rule in {@code TaskServiceImpl#findAccessibleTask}.)
     */
    static Specification<Task> visibleTo(UUID userId) {
        return (root, query, builder) -> builder.equal(root.get("owner").get("id"), userId);
    }

    /** A null status means "no filter". */
    static Specification<Task> hasStatus(TaskStatus status) {
        if (status == null) {
            return Specification.unrestricted();
        }
        return (root, query, builder) -> builder.equal(root.get("status"), status);
    }

    /** A null priority means "no filter". */
    static Specification<Task> hasPriority(TaskPriority priority) {
        if (priority == null) {
            return Specification.unrestricted();
        }
        return (root, query, builder) -> builder.equal(root.get("priority"), priority);
    }
}
