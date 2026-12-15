package com.aiman.ingat_lah.auth.refresh;

import com.aiman.ingat_lah.common.OpaqueTokens;
import com.aiman.ingat_lah.common.exception.UnauthorizedException;
import com.aiman.ingat_lah.user.User;
import com.github.f4b6a3.uuid.UuidCreator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

/**
 * Opaque, single-use refresh tokens, stored only as a hash (see {@link OpaqueTokens}).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RefreshTokenServiceImpl implements RefreshTokenService {

    /** One successor from the normal rotation, plus at most one from the grace window. */
    private static final int MAX_SUCCESSORS = 2;
    private static final String INVALID_MSG = "Invalid refresh token";

    private final RefreshTokenRepository refreshTokenRepository;
    private final RefreshTokenProperties properties;

    @Override
    @Transactional
    public String issue(User user) {
        return create(user, UuidCreator.getTimeOrderedEpoch(), null, Instant.now());
    }

    /**
     * noRollbackFor: a family revoked on reuse must stay revoked even though we then throw.
     * <p>
     * Order of checks: unknown, then expired (an expired token is just rejected, it does not revoke anything),
     * then revoked (grace-window re-issue or reuse detection), then a normal rotation.
     */
    @Override
    @Transactional(noRollbackFor = UnauthorizedException.class)
    public RotatedRefreshToken rotate(String rawToken) {
        Instant now = Instant.now();
        RefreshToken current = refreshTokenRepository.findByTokenHash(OpaqueTokens.hash(rawToken))
                .orElseThrow(() -> new UnauthorizedException(INVALID_MSG));
        User user = current.getUser();

        if (current.isExpired(now)) {
            throw new UnauthorizedException("Refresh token has expired");
        }
        if (current.isRevoked()) {
            if (canBeReissuedInGraceWindow(current, now)) {
                // Another request rotated this token a moment ago (two tabs, parallel 401s).
                // Give this one its own token in the same family instead of treating it as theft.
                return new RotatedRefreshToken(create(user, current.getFamilyId(), current.getId(), now), user);
            }
            if (current.getRevokedReason() == RevocationReason.ROTATED) {
                int revoked = refreshTokenRepository.revokeFamily(
                        current.getFamilyId(), RevocationReason.REUSE_DETECTED, now);
                log.warn("Refresh token reuse detected for user {}: family {} revoked ({} active token(s))",
                        user.getId(), current.getFamilyId(), revoked);
            }
            throw new UnauthorizedException(INVALID_MSG);
        }

        current.revoke(RevocationReason.ROTATED, now);
        return new RotatedRefreshToken(create(user, current.getFamilyId(), current.getId(), now), user);
    }

    /**
     * Logout. The family is locked before it is revoked: a rotation that is still in progress holds the lock on its
     * token, so this waits for it to commit, and the revoke that follows (a new statement, so a new snapshot) also
     * sees the token that rotation created. Without the lock that token could survive the logout.
     */
    @Override
    @Transactional
    public void revoke(String rawToken) {
        refreshTokenRepository.findByTokenHash(OpaqueTokens.hash(rawToken)).ifPresent(token -> {
            refreshTokenRepository.findAllByFamilyIdOrderById(token.getFamilyId());
            refreshTokenRepository.revokeFamily(token.getFamilyId(), RevocationReason.LOGOUT, Instant.now());
        });
    }

    @Override
    @Transactional
    public int purgeExpired() {
        return refreshTokenRepository.deleteExpiredBefore(Instant.now());
    }

    /**
     * A rotated token may be used once more, only when all of these hold:
     * <ul>
     *   <li>it was rotated normally and less than the grace period ago (so two tabs refreshing together are fine);</li>
     *   <li>it has not been re-issued already: it has at most one successor, so a copied token cannot be replayed to
     *       mint unlimited sessions;</li>
     *   <li>its session is still alive, so a replay cannot undo a logout or a reuse revocation.</li>
     * </ul>
     */
    private boolean canBeReissuedInGraceWindow(RefreshToken token, Instant now) {
        return token.getRevokedReason() == RevocationReason.ROTATED
                && token.getRevokedAt().plus(properties.reuseGrace()).isAfter(now)
                && refreshTokenRepository.countByParentId(token.getId()) < MAX_SUCCESSORS
                && refreshTokenRepository.existsByFamilyIdAndRevokedAtIsNull(token.getFamilyId());
    }

    private String create(User user, UUID familyId, UUID parentId, Instant now) {
        String rawToken = OpaqueTokens.generate();

        RefreshToken token = new RefreshToken();
        token.setUser(user);
        token.setTokenHash(OpaqueTokens.hash(rawToken));
        token.setFamilyId(familyId);
        token.setParentId(parentId);
        token.setExpiresAt(now.plus(properties.expiration()));
        refreshTokenRepository.save(token);
        return rawToken;
    }
}
