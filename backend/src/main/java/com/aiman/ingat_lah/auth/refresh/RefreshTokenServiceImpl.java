package com.aiman.ingat_lah.auth.refresh;

import com.aiman.ingat_lah.common.exception.UnauthorizedException;
import com.aiman.ingat_lah.user.User;
import com.github.f4b6a3.uuid.UuidCreator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;

/**
 * Opaque, single-use refresh tokens: 256 random bits, stored only as a SHA-256 hash.
 * A fast hash is fine here (unlike passwords): the input is random, so there is nothing to brute-force.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RefreshTokenServiceImpl implements RefreshTokenService {

    private static final int TOKEN_BYTES = 32;
    private static final String INVALID_MSG = "Invalid refresh token";

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final Base64.Encoder BASE64_URL = Base64.getUrlEncoder().withoutPadding();

    private final RefreshTokenRepository refreshTokenRepository;
    private final RefreshTokenProperties properties;

    @Override
    @Transactional
    public String issue(User user) {
        return create(user, UuidCreator.getTimeOrderedEpoch(), Instant.now());
    }

    /** noRollbackFor: a family revoked on reuse must stay revoked even though we then throw. */
    @Override
    @Transactional(noRollbackFor = UnauthorizedException.class)
    public RotatedRefreshToken rotate(String rawToken) {
        Instant now = Instant.now();
        RefreshToken current = refreshTokenRepository.findByTokenHash(hash(rawToken))
                .orElseThrow(() -> new UnauthorizedException(INVALID_MSG));
        User user = current.getUser();

        if (current.isRevoked()) {
            if (isConcurrentRotation(current, now)) {
                // Another request rotated this token a moment ago (two tabs, parallel 401s).
                // Give this one its own token in the same family instead of treating it as theft.
                return new RotatedRefreshToken(create(user, current.getFamilyId(), now), user);
            }
            if (current.getRevokedReason() == RevocationReason.ROTATED) {
                int revoked = refreshTokenRepository.revokeFamily(
                        current.getFamilyId(), RevocationReason.REUSE_DETECTED, now);
                log.warn("Refresh token reuse detected for user {}: family {} revoked ({} active token(s))",
                        user.getId(), current.getFamilyId(), revoked);
            }
            throw new UnauthorizedException(INVALID_MSG);
        }
        if (current.isExpired(now)) {
            throw new UnauthorizedException("Refresh token has expired");
        }

        current.revoke(RevocationReason.ROTATED, now);
        return new RotatedRefreshToken(create(user, current.getFamilyId(), now), user);
    }

    @Override
    @Transactional
    public void revoke(String rawToken) {
        refreshTokenRepository.findByTokenHash(hash(rawToken))
                .ifPresent(token -> refreshTokenRepository.revokeFamily(
                        token.getFamilyId(), RevocationReason.LOGOUT, Instant.now()));
    }

    @Override
    @Transactional
    public int purgeExpired() {
        return refreshTokenRepository.deleteExpiredBefore(Instant.now());
    }

    @Override
    public Duration expiration() {
        return properties.expiration();
    }

    /**
     * Within the grace window after a normal rotation, and only while the family is still alive.
     * The second check stops a replayed token from reviving a family that was logged out or revoked meanwhile.
     */
    private boolean isConcurrentRotation(RefreshToken token, Instant now) {
        return token.getRevokedReason() == RevocationReason.ROTATED
                && token.getRevokedAt().plus(properties.reuseGrace()).isAfter(now)
                && refreshTokenRepository.existsByFamilyIdAndRevokedAtIsNull(token.getFamilyId());
    }

    private String create(User user, UUID familyId, Instant now) {
        byte[] bytes = new byte[TOKEN_BYTES];
        SECURE_RANDOM.nextBytes(bytes);
        String rawToken = BASE64_URL.encodeToString(bytes);

        RefreshToken token = new RefreshToken();
        token.setUser(user);
        token.setTokenHash(hash(rawToken));
        token.setFamilyId(familyId);
        token.setExpiresAt(now.plus(properties.expiration()));
        refreshTokenRepository.save(token);
        return rawToken;
    }

    private static String hash(String rawToken) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(rawToken.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 is not available", ex);
        }
    }
}
