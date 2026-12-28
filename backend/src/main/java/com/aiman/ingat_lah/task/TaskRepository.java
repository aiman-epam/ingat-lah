package com.aiman.ingat_lah.task;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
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

    /**
     * Tasks whose reminder is due: due on {@code today}, not DONE, not reminded yet, with an assignee (a personal task's
     * assignee is its owner). A team task of a deleted team is left out. Only today counts, so a task that was due
     * yesterday is never reminded late. A task whose mail failed 3 times is left out. The caller passes the page size as the cap on one run.
     */
    @Query("""
            select t from Task t join fetch t.assignee
            where t.dueDate = :today and t.status <> com.aiman.ingat_lah.task.TaskStatus.DONE
              and t.reminderSentAt is null and t.reminderFailures < 3
              and (t.teamId is null or exists (select 1 from Team tm where tm.id = t.teamId))
            order by t.createdAt, t.id
            """)
    List<Task> findDueForReminder(LocalDate today, Pageable pageable);

    /**
     * Claim the reminder of one task. One UPDATE that still checks every condition, so of two instances only one gets
     * 1, and a task that was finished, deleted, reassigned or moved to another day a moment ago gets 0 (the mail
     * goes to the assignee that was read, so it must still be the assignee). It does not change
     * {@code version} or {@code updated_at}: a reminder must not fail the edit of a person who has the task open.
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update Task t set t.reminderSentAt = :now
            where t.id = :id and t.assignee.id = :assigneeId and t.dueDate = :today and t.reminderSentAt is null
              and t.deletedAt is null and t.status <> com.aiman.ingat_lah.task.TaskStatus.DONE
              and (t.teamId is null or exists (select 1 from Team tm where tm.id = t.teamId))
            """)
    int claimReminder(UUID id, UUID assigneeId, LocalDate today, Instant now);

    /**
     * The mail could not be sent: give the claim back and count the failure, so the next run tries again (the same
     * day only, and at most 3 times in all).
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update Task t set t.reminderSentAt = null, t.reminderFailures = t.reminderFailures + 1 where t.id = :id and t.reminderSentAt = :claimedAt")
    int releaseReminder(UUID id, Instant claimedAt);
}
