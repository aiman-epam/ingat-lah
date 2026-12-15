package com.aiman.ingat_lah.team;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface TeamInviteRepository extends JpaRepository<TeamInvite, UUID> {

    /** The invite that is not revoked, if any. It may already be expired. */
    Optional<TeamInvite> findByTeamIdAndRevokedAtIsNull(UUID teamId);

    /**
     * The team a token opens: not revoked, not expired, and the team is not deleted (the join applies the
     * {@code @SQLRestriction} on {@code Team}). It returns an id, not the invite, so asking again after the team is
     * locked reads the database and never a stale cached row.
     */
    @Query("select i.team.id from TeamInvite i join i.team where i.tokenHash = :tokenHash and i.revokedAt is null and i.expiresAt > :now")
    Optional<UUID> findOpenTeamId(String tokenHash, Instant now);
}
