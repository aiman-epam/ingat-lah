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

    /** True when this user was sent a link after {@code since}: the sender waits instead of sending another. */
    @Query("select count(v) > 0 from EmailVerification v where v.user.id = :userId and v.createdAt > :since")
    boolean existsSentAfter(UUID userId, Instant since);

    /** Returns how many rows it deleted. Two requests with the same link race here, and only one gets 1. */
    @Modifying
    @Query("delete from EmailVerification v where v.id = :id")
    int deleteOne(UUID id);

    @Modifying
    @Query("delete from EmailVerification v where v.user.id = :userId")
    int deleteByUserId(UUID userId);

    @Modifying
    @Query("delete from EmailVerification v where v.expiresAt < :now")
    int deleteExpired(Instant now);
}
