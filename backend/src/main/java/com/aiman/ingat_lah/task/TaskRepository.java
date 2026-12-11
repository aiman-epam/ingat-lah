package com.aiman.ingat_lah.task;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.Optional;
import java.util.UUID;

public interface TaskRepository extends JpaRepository<Task, UUID>, JpaSpecificationExecutor<Task> {

    /**
     * The task list. Owner and assignee are fetched in the same query, because every list item shows them: without
     * this a page of 20 tasks would run up to 40 extra queries. Callers build the visibility rule with
     * {@link TaskSpecifications#visibleTo}.
     */
    @Override
    @EntityGraph(attributePaths = {"owner", "assignee"})
    Page<Task> findAll(Specification<Task> specification, Pageable pageable);


    /**
     * The access rule as a query: personal mode means "tasks I own". Only {@code TaskServiceImpl#findAccessibleTask}
     * calls this; team mode will replace it with a query that also allows team members.
     * Deleted tasks are excluded by {@code @SQLRestriction} on {@link Task}.
     */
    @EntityGraph(attributePaths = {"owner", "assignee"})
    Optional<Task> findByIdAndOwnerId(UUID id, UUID ownerId);
}
