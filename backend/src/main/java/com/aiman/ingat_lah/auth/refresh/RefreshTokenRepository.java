package com.aiman.ingat_lah.auth.refresh;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RefreshTokenRepository extends JpaRepository<RefreshToken, UUID> {

    /**
     * Row lock: two concurrent refreshes with the same token are handled one after the other,
     * so the second one sees the first one's rotation. The user is fetched too, because the caller needs it after the transaction.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @EntityGraph(attributePaths = "user")
    Optional<RefreshToken> findByTokenHash(String tokenHash);

    boolean existsByFamilyIdAndRevokedAtIsNull(UUID familyId);

    /** How many tokens a token has been replaced by: 1 after a normal rotation, 2 after a grace-window re-issue. */
    long countByParentId(UUID parentId);

    /**
     * Locks every token of a session, in a fixed order so two concurrent logouts cannot deadlock. A logout takes
     * these locks before revoking, so it waits for a rotation that is still in progress and then sees the token
     * that rotation created.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    List<RefreshToken> findAllByFamilyIdOrderById(UUID familyId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update RefreshToken t
               set t.revokedAt = :now, t.revokedReason = :reason, t.updatedAt = :now
             where t.familyId = :familyId and t.revokedAt is null
            """)
    int revokeFamily(@Param("familyId") UUID familyId,
                     @Param("reason") RevocationReason reason,
                     @Param("now") Instant now);

    @Modifying
    @Query("delete from RefreshToken t where t.expiresAt < :cutoff")
    int deleteExpiredBefore(@Param("cutoff") Instant cutoff);
}
