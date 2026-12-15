package com.aiman.ingat_lah.team;

import com.aiman.ingat_lah.common.BaseEntity;
import com.aiman.ingat_lah.user.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.DynamicUpdate;

import java.time.Instant;

/** Only the hash of the token is stored. A team has at most one invite that is not revoked (a partial unique index). */
@Getter
@Setter
@Entity
@Table(name = "team_invites")
@DynamicUpdate
public class TeamInvite extends BaseEntity {

    @Setter(AccessLevel.NONE)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "team_id", nullable = false, updatable = false)
    private Team team;

    /** SHA-256 of the raw token, hex encoded. */
    @Setter(AccessLevel.NONE)
    @Column(name = "token_hash", nullable = false, updatable = false, length = 64)
    private String tokenHash;

    @Setter(AccessLevel.NONE)
    @Column(name = "expires_at", nullable = false, updatable = false)
    private Instant expiresAt;

    @Setter(AccessLevel.NONE)
    @Column(name = "revoked_at")
    private Instant revokedAt;

    @Setter(AccessLevel.NONE)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "created_by", nullable = false, updatable = false)
    private User createdBy;

    public static TeamInvite of(Team team, User createdBy, String tokenHash, Instant expiresAt) {
        TeamInvite invite = new TeamInvite();
        invite.team = team;
        invite.createdBy = createdBy;
        invite.tokenHash = tokenHash;
        invite.expiresAt = expiresAt;
        return invite;
    }

    public void revoke(Instant now) {
        this.revokedAt = now;
    }
}
