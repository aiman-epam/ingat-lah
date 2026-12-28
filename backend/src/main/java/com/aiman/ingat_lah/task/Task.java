package com.aiman.ingat_lah.task;

import com.aiman.ingat_lah.common.BaseEntity;
import com.aiman.ingat_lah.user.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.Formula;
import org.hibernate.annotations.SQLDelete;
import org.hibernate.annotations.SQLRestriction;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

/**
 * Soft-deleted: {@link SQLRestriction} hides rows with {@code deleted_at} set from every query, including
 * {@code findById}. {@link SQLDelete} turns an accidental {@code repository.delete()} into a soft delete too,
 * so rows are never removed. The normal path is {@link #markDeleted(Instant)}.
 * <p>
 * {@link DynamicUpdate}: an UPDATE only writes the columns that changed. Without it, Hibernate writes every column, so a
 * request that loaded the task before a delete and saved after it would write {@code deleted_at = NULL} and bring the
 * task back.
 * <p>
 * {@link Version}: every change adds 1. A write that started from an older version fails, so two edits of the same
 * task are never last-write-wins. {@code PUT} also compares the version the client sends (see
 * {@code TaskServiceImpl.update}), which catches an edit made from a stale screen.
 * <p>
 * Status, completion and deletion have no setters: they change only through the methods below,
 * so {@code status} and {@code completedAt} can't get out of sync.
 */
@Getter
@Setter
@Entity
@Table(name = "tasks")
@DynamicUpdate
@SQLRestriction("deleted_at IS NULL")
@SQLDelete(sql = "UPDATE tasks SET deleted_at = now(), updated_at = now(), version = version + 1 WHERE id = ? AND version = ?")
public class Task extends BaseEntity {

    @Setter(AccessLevel.NONE)
    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "title", nullable = false, length = 200)
    private String title;

    @Column(name = "description", length = 2000)
    private String description;

    @Setter(AccessLevel.NONE)
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private TaskStatus status = TaskStatus.TODO;

    @Enumerated(EnumType.STRING)
    @Column(name = "priority", nullable = false, length = 10)
    private TaskPriority priority = TaskPriority.MEDIUM;

    @Setter(AccessLevel.NONE)
    @Column(name = "due_date")
    private LocalDate dueDate;

    /**
     * When the reminder email for the due date was claimed, or null. Only the reminder job sets it (one UPDATE in
     * {@link TaskRepository#claimReminder}), so it has no setter. {@link #setDueDate} clears it.
     */
    @Setter(AccessLevel.NONE)
    @Column(name = "reminder_sent_at")
    private Instant reminderSentAt;

    /** Mails that failed for this due date. Changed only by {@link TaskRepository#releaseReminder}. */
    @Setter(AccessLevel.NONE)
    @Column(name = "reminder_failures", nullable = false)
    private short reminderFailures;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id", nullable = false, updatable = false)
    private User owner;

    /** Null when the assignee left the team. A personal task always has its owner here. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "assignee_id")
    private User assignee;

    /**
     * The team that shares this task, or null for a personal task. Set when the task is created and never changed.
     * A plain id and not a relation: the foreign key is in the database, and membership is checked by the service.
     */
    @Column(name = "team_id", updatable = false)
    private UUID teamId;

    /**
     * Read-only sort keys. The enums are stored as text, so sorting by the column gives HIGH, LOW, MEDIUM
     * (alphabetical). These give LOW, MEDIUM, HIGH and TODO, IN_PROGRESS, IN_REVIEW, DONE. Only {@link TaskSortPolicy} uses them.
     */
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    @Formula("CASE priority WHEN 'LOW' THEN 1 WHEN 'MEDIUM' THEN 2 WHEN 'HIGH' THEN 3 END")
    private Integer priorityRank;

    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    @Formula("CASE status WHEN 'TODO' THEN 1 WHEN 'IN_PROGRESS' THEN 2 WHEN 'IN_REVIEW' THEN 3 WHEN 'DONE' THEN 4 END")
    private Integer statusRank;

    @Setter(AccessLevel.NONE)
    @Column(name = "completed_at")
    private Instant completedAt;

    @Setter(AccessLevel.NONE)
    @Column(name = "deleted_at")
    private Instant deletedAt;

    /** A new due date gets its own reminder, so a changed date clears {@code reminderSentAt}. */
    public void setDueDate(LocalDate dueDate) {
        if (!Objects.equals(this.dueDate, dueDate)) {
            this.reminderSentAt = null;
            this.reminderFailures = 0;
        }
        this.dueDate = dueDate;
    }

    /** {@code completedAt} is set when the task becomes DONE and cleared when it leaves DONE. */
    public void changeStatus(TaskStatus newStatus, Instant now) {
        if (newStatus == status) {
            return;
        }
        this.status = newStatus;
        this.completedAt = newStatus == TaskStatus.DONE ? now : null;
    }

    public void markDeleted(Instant now) {
        this.deletedAt = now;
    }
}
