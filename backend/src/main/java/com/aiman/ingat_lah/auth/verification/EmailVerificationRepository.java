package com.aiman.ingat_lah.auth.verification;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface EmailVerificationRepository extends JpaRepository<EmailVerification, UUID> {

    /** The link for a token hash, if any. It may be expired. */
    Optional<EmailVerification> findByTokenHash(String tokenHash);

    Optional<EmailVerification> findByUserId(UUID userId);

    /**
     * Uses up the link: deletes the row only if it still holds this token and is not expired. Returns how many rows it
     * deleted. Two requests with the same link race here and only one gets 1, and a link replaced a moment ago gets 0.
     */
    @Modifying
    @Query("delete from EmailVerification v where v.id = :id and v.tokenHash = :tokenHash and v.expiresAt > :now")
    int deleteIfUnused(UUID id, String tokenHash, Instant now);

    @Modifying
    @Query("delete from EmailVerification v where v.expiresAt < :now")
    int deleteExpired(Instant now);
}
