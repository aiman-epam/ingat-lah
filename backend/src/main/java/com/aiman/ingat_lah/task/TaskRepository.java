package com.aiman.ingat_lah.task;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface TaskRepository extends JpaRepository<Task, UUID> {

    /**
     * The access rule as a query: personal mode means "tasks I own". Only {@code TaskServiceImpl#findAccessibleTask}
     * calls this; team mode will replace it with a query that also allows team members.
     * Deleted tasks are excluded by {@code @SQLRestriction} on {@link Task}.
     */
    @EntityGraph(attributePaths = {"owner", "assignee"})
    Optional<Task> findByIdAndOwnerId(UUID id, UUID ownerId);
}
