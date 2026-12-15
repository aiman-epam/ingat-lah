package com.aiman.ingat_lah.task;

import com.aiman.ingat_lah.user.User;
import com.github.f4b6a3.uuid.UuidCreator;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import lombok.Getter;
import org.hibernate.Hibernate;
import org.hibernate.annotations.Immutable;
import org.springframework.data.domain.Persistable;

import java.time.Instant;
import java.util.UUID;

/**
 * One change to a team task. {@link Immutable}: Hibernate never updates a row, there are no setters, and
 * {@link TaskHistoryRepository} has no update or delete method. Not a {@code BaseEntity}, because a row has no
 * {@code updated_at}. The task is a plain id: Hibernate hides soft-deleted tasks, and the history must outlive them.
 * <p>
 * For {@link TaskHistoryAction#ASSIGNED} the old and new values are user ids as text (a name can change).
 */
@Getter
@Entity
@Immutable
@Table(name = "task_history")
public class TaskHistory implements Persistable<UUID> {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id = UuidCreator.getTimeOrderedEpoch();

    @Column(name = "task_id", nullable = false, updatable = false)
    private UUID taskId;

    @Column(name = "team_id", nullable = false, updatable = false)
    private UUID teamId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "changed_by", nullable = false, updatable = false)
    private User changedBy;

    @Enumerated(EnumType.STRING)
    @Column(name = "action", nullable = false, length = 20, updatable = false)
    private TaskHistoryAction action;

    @Column(name = "field", length = 30, updatable = false)
    private String field;

    @Column(name = "old_value", updatable = false)
    private String oldValue;

    @Column(name = "new_value", updatable = false)
    private String newValue;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Transient
    private boolean newEntity = true;

    static TaskHistory of(UUID taskId, UUID teamId, User changedBy, TaskHistoryAction action,
                          String field, String oldValue, String newValue, Instant createdAt) {
        TaskHistory row = new TaskHistory();
        row.taskId = taskId;
        row.teamId = teamId;
        row.changedBy = changedBy;
        row.action = action;
        row.field = field;
        row.oldValue = oldValue;
        row.newValue = newValue;
        row.createdAt = createdAt;
        return row;
    }

    @Override
    public boolean isNew() {
        return newEntity;
    }

    @PostLoad
    @PostPersist
    void markNotNew() {
        this.newEntity = false;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof TaskHistory other) || Hibernate.getClass(this) != Hibernate.getClass(other)) {
            return false;
        }
        return id.equals(other.id);
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }
}
