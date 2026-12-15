package com.aiman.ingat_lah.task;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.List;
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
     * One task. {@code TaskServiceImpl#findAccessibleTask} calls it with {@link TaskSpecifications#visibleTo} and
     * {@link TaskSpecifications#hasId}, so a single task and a list follow the same rule. Deleted tasks are excluded by
     * {@code @SQLRestriction} on {@link Task}.
     */
    @Override
    @EntityGraph(attributePaths = {"owner", "assignee"})
    Optional<Task> findOne(Specification<Task> specification);

    /** The tasks of a team that are assigned to one user. Deleted tasks are not in it ({@code @SQLRestriction}). */
    @Query("select t.id from Task t where t.teamId = :teamId and t.assignee.id = :userId")
    List<UUID> findIdsAssignedTo(UUID teamId, UUID userId);

    /**
     * A member leaves or is removed: their tasks in that team become unassigned. One statement, so it skips Hibernate's
     * own version bump, which is done here by hand. The persistence context is cleared so no stale task is read afterwards.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update Task t set t.assignee = null, t.version = t.version + 1, t.updatedAt = :now where t.teamId = :teamId and t.assignee.id = :userId")
    int unassignInTeam(UUID teamId, UUID userId, Instant now);
}
