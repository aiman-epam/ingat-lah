package com.aiman.ingat_lah.auth.verification;

import com.aiman.ingat_lah.common.BaseEntity;
import com.aiman.ingat_lah.user.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import lombok.Getter;

import java.time.Instant;

/**
 * The link that proves an email. Only the SHA-256 hash of the token is stored. A user has at most one, and using it
 * deletes it, so it works once.
 */
@Getter
@Entity
@Table(name = "email_verifications")
public class EmailVerification extends BaseEntity {

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, updatable = false)
    private User user;

    @Column(name = "token_hash", nullable = false, updatable = false, length = 64)
    private String tokenHash;

    @Column(name = "expires_at", nullable = false, updatable = false)
    private Instant expiresAt;

    public static EmailVerification of(User user, String tokenHash, Instant expiresAt) {
        EmailVerification verification = new EmailVerification();
        verification.user = user;
        verification.tokenHash = tokenHash;
        verification.expiresAt = expiresAt;
        return verification;
    }
}
