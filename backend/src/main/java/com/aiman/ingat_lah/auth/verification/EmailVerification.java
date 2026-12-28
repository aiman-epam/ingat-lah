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

import java.time.Duration;
import java.time.Instant;

/**
 * The link that proves an email, one row per user. Only the SHA-256 hash of the token is stored. A new link replaces the
 * token in this row, and using it deletes the row, so a link works once.
 * <p>
 * The row also counts the mails sent in the current window, so the mail to one address is capped across restarts and
 * instances: {@link #mayReceiveLink} says whether another may go out, {@link #replaceLink} records it.
 */
@Getter
@Entity
@Table(name = "email_verifications")
public class EmailVerification extends BaseEntity {

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, updatable = false)
    private User user;

    @Column(name = "token_hash", nullable = false, length = 64)
    private String tokenHash;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "last_sent_at", nullable = false)
    private Instant lastSentAt;

    @Column(name = "window_started_at", nullable = false)
    private Instant windowStartedAt;

    @Column(name = "send_count", nullable = false)
    private short sendCount;

    /** The first link of a user. Counts as the first mail of a new window. */
    public static EmailVerification first(User user, String tokenHash, Instant expiresAt, Instant now) {
        EmailVerification verification = new EmailVerification();
        verification.user = user;
        verification.tokenHash = tokenHash;
        verification.expiresAt = expiresAt;
        verification.lastSentAt = now;
        verification.windowStartedAt = now;
        verification.sendCount = 1;
        return verification;
    }

    /**
     * Whether one more mail may go out now: fewer than {@code maxMails} in the current window, and, when
     * {@code respectGap} is true, at least {@code gap} since the last one. A window that has ended starts over.
     */
    public boolean mayReceiveLink(Instant now, Duration window, int maxMails, boolean respectGap, Duration gap) {
        boolean windowOver = !now.isBefore(windowStartedAt.plus(window));
        if (!windowOver && sendCount >= maxMails) {
            return false;
        }
        return !respectGap || !now.isBefore(lastSentAt.plus(gap));
    }

    /** Puts a new token in place of the old one, so the old link stops working, and counts the mail. */
    public void replaceLink(String newTokenHash, Instant newExpiresAt, Instant now, Duration window) {
        if (!now.isBefore(windowStartedAt.plus(window))) {
            windowStartedAt = now;
            sendCount = 0;
        }
        sendCount++;
        lastSentAt = now;
        tokenHash = newTokenHash;
        expiresAt = newExpiresAt;
    }
}
