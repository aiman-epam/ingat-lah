package com.aiman.ingat_lah.task;

import com.aiman.ingat_lah.team.Team;
import com.aiman.ingat_lah.team.TeamMember;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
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
     * The one place that says which tasks a user can see, in a list and for a single task: a personal task they own, or
     * any task of a team they belong to. A deleted team has no members as far as this is concerned (the join to
     * {@code Team} applies its {@code @SQLRestriction}), so its tasks are hidden. An owner who left the team no longer sees
     * its task. No other code may compare {@code owner} with the user.
     */
    static Specification<Task> visibleTo(UUID userId) {
        return (root, query, builder) -> {
            Subquery<UUID> myTeams = query.subquery(UUID.class);
            Root<TeamMember> membership = myTeams.from(TeamMember.class);
            Join<TeamMember, Team> team = membership.join("team");
            myTeams.select(team.get("id")).where(builder.equal(membership.get("user").get("id"), userId));

            Predicate myPersonalTask = builder.and(
                    builder.isNull(root.get("teamId")),
                    builder.equal(root.get("owner").get("id"), userId));
            return builder.or(myPersonalTask, root.get("teamId").in(myTeams));
        };
    }

    static Specification<Task> hasId(UUID taskId) {
        return (root, query, builder) -> builder.equal(root.get("id"), taskId);
    }

    /** A null team means "no filter". */
    static Specification<Task> inTeam(UUID teamId) {
        if (teamId == null) {
            return Specification.unrestricted();
        }
        return (root, query, builder) -> builder.equal(root.get("teamId"), teamId);
    }

    /** Personal tasks only. */
    static Specification<Task> isPersonal() {
        return (root, query, builder) -> builder.isNull(root.get("teamId"));
    }

    /** Team tasks only. */
    static Specification<Task> isTeamTask() {
        return (root, query, builder) -> builder.isNotNull(root.get("teamId"));
    }

    /**
     * "My work": a personal task, or a team task whose current assignee is the user. Always combine it with
     * {@link #visibleTo}, which decides what the user may see at all (a member who left sees nothing of the team).
     */
    static Specification<Task> myWork(UUID userId) {
        return (root, query, builder) -> builder.or(
                builder.isNull(root.get("teamId")),
                builder.equal(root.get("assignee").get("id"), userId));
    }

    /** Tasks that are not finished. The task list is for work still to do. */
    static Specification<Task> notDone() {
        return (root, query, builder) -> builder.notEqual(root.get("status"), TaskStatus.DONE);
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
