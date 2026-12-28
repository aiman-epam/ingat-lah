package com.aiman.ingat_lah.user;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.Hibernate;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;
import org.springframework.data.domain.Persistable;

import java.time.Instant;
import java.util.UUID;

/**
 * The password hash of one user, kept apart from {@link User} so that no query for a user reads it. Only the login and
 * register paths touch this entity. There is deliberately no association to {@code User}, so a join cannot pull it in.
 * <p>
 * The id is the user's id (one row per user), so this does not extend {@code BaseEntity}, which would generate a
 * second, unrelated id. It repeats the two things {@code BaseEntity} gives the other entities: {@link Persistable}
 * (one INSERT per {@code save()}) and equality by id.
 */
@Entity
@Table(name = "user_credentials")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class UserCredential implements Persistable<UUID> {

    @Id
    @Getter
    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Getter
    @Column(name = "password_hash", nullable = false, length = 100)
    private String passwordHash;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Transient
    private boolean newEntity = true;

    public UserCredential(UUID userId, String passwordHash) {
        this.userId = userId;
        this.passwordHash = passwordHash;
    }

    public void changePasswordHash(String passwordHash) {
        this.passwordHash = passwordHash;
    }

    @Override
    public UUID getId() {
        return userId;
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
        if (!(o instanceof UserCredential other) || Hibernate.getClass(this) != Hibernate.getClass(other)) {
            return false;
        }
        return userId.equals(other.userId);
    }

    @Override
    public int hashCode() {
        return userId.hashCode();
    }

    /** Never print the hash. */
    @Override
    public String toString() {
        return "UserCredential[userId=" + userId + "]";
    }
}
