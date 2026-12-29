package com.aiman.ingat_lah.team;

import com.aiman.ingat_lah.common.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.SQLDelete;
import org.hibernate.annotations.SQLRestriction;

import java.time.Instant;

/**
 * Soft-deleted like {@code Task}: {@link SQLRestriction} hides a deleted team from every query, and
 * {@link DynamicUpdate} keeps a stale save from writing {@code deleted_at = NULL} and bringing it back.
 */
@Getter
@Setter
@Entity
@Table(name = "teams")
@DynamicUpdate
@SQLRestriction("deleted_at IS NULL")
@SQLDelete(sql = "UPDATE teams SET deleted_at = now(), updated_at = now() WHERE id = ?")
public class Team extends BaseEntity {

    @Column(name = "name", nullable = false, length = 100)
    private String name;

    @Column(name = "description", length = 500)
    private String description;

    @Setter(AccessLevel.NONE)
    @Column(name = "deleted_at")
    private Instant deletedAt;

    public void markDeleted(Instant now) {
        this.deletedAt = now;
    }
}
