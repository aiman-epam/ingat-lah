package com.aiman.ingat_lah.auth.refresh;

import com.aiman.ingat_lah.TestcontainersConfiguration;
import com.aiman.ingat_lah.common.exception.UnauthorizedException;
import com.aiman.ingat_lah.user.User;
import com.aiman.ingat_lah.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Runs against a real PostgreSQL: rotation, the row locks and the bulk revoke only mean something on a real database.
 * Not transactional, because the concurrency tests need separate committed transactions.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class RefreshTokenServiceImplTest {

    @Autowired
    private RefreshTokenService refreshTokens;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private User user;

    @BeforeEach
    void createUser() {
        User newUser = new User();
        newUser.setEmail(UUID.randomUUID() + "@example.com");
        newUser.setFullName("Test User");
        newUser.setPasswordHash("not-a-real-hash");
        user = userRepository.save(newUser);
    }

    @Test
    void rotate_issuesANewToken_andRevokesTheOldOne() {
        String first = refreshTokens.issue(user);

        RotatedRefreshToken rotated = refreshTokens.rotate(first);

        assertThat(rotated.rawToken()).isNotEqualTo(first);
        assertThat(rotated.user().getId()).isEqualTo(user.getId());
        assertThat(revokedReason(first)).isEqualTo("ROTATED");
        assertThat(revokedReason(rotated.rawToken())).isNull();
        assertThat(familyOf(rotated.rawToken())).isEqualTo(familyOf(first));
        assertThat(parentOf(rotated.rawToken())).isEqualTo(idOf(first));
    }

    @Test
    void rotate_unknownToken_isRejected() {
        assertThatThrownBy(() -> refreshTokens.rotate("not-a-token"))
                .isInstanceOf(UnauthorizedException.class)
                .hasMessage("Invalid refresh token");
    }

    @Test
    void rotate_expiredToken_isRejected_withoutRevokingTheSession() {
        String token = refreshTokens.issue(user);
        jdbc.update("update refresh_tokens set expires_at = now() - interval '1 minute' where token_hash = ?", hash(token));

        assertThatThrownBy(() -> refreshTokens.rotate(token))
                .isInstanceOf(UnauthorizedException.class)
                .hasMessage("Refresh token has expired");
        assertThat(revokedReason(token)).isNull();
    }

    @Test
    void rotate_expiredTokenInsideTheGraceWindow_isNotReissued() {
        String first = refreshTokens.issue(user);
        refreshTokens.rotate(first);
        jdbc.update("update refresh_tokens set expires_at = now() - interval '1 minute' where token_hash = ?", hash(first));

        assertThatThrownBy(() -> refreshTokens.rotate(first))
                .isInstanceOf(UnauthorizedException.class)
                .hasMessage("Refresh token has expired");
        assertThat(activeTokensInSessionOf(first)).isEqualTo(1);
    }

    @Test
    void replayInsideTheGraceWindow_isAllowedOnce_thenTheSessionIsRevoked() {
        String first = refreshTokens.issue(user);
        String second = refreshTokens.rotate(first).rawToken();

        // A parallel request (a second tab) that still holds the first token gets its own token.
        RotatedRefreshToken parallel = refreshTokens.rotate(first);
        assertThat(parallel.rawToken()).isNotIn(first, second);
        assertThat(activeTokensInSessionOf(first)).isEqualTo(2);

        // A second replay is not a race any more: treat it as theft.
        assertThatThrownBy(() -> refreshTokens.rotate(first)).isInstanceOf(UnauthorizedException.class);
        assertThat(activeTokensInSessionOf(first)).isZero();
        assertThat(revokedReason(second)).isEqualTo("REUSE_DETECTED");
        assertThat(revokedReason(parallel.rawToken())).isEqualTo("REUSE_DETECTED");
    }

    @Test
    void replayAfterTheGraceWindow_revokesTheWholeSession() {
        String first = refreshTokens.issue(user);
        String second = refreshTokens.rotate(first).rawToken();
        jdbc.update("update refresh_tokens set revoked_at = revoked_at - interval '1 minute' where token_hash = ?",
                hash(first));

        assertThatThrownBy(() -> refreshTokens.rotate(first)).isInstanceOf(UnauthorizedException.class);

        assertThat(revokedReason(second)).isEqualTo("REUSE_DETECTED");
        assertThatThrownBy(() -> refreshTokens.rotate(second)).isInstanceOf(UnauthorizedException.class);
    }

    @Test
    void revoke_endsTheWholeSession_andAReplayCannotRevive_it() {
        String first = refreshTokens.issue(user);
        String second = refreshTokens.rotate(first).rawToken();

        refreshTokens.revoke(second);

        assertThat(revokedReason(second)).isEqualTo("LOGOUT");
        assertThatThrownBy(() -> refreshTokens.rotate(second)).isInstanceOf(UnauthorizedException.class);
        // The first token was rotated a moment ago, so it is still inside the grace window. It must not revive the session.
        assertThatThrownBy(() -> refreshTokens.rotate(first)).isInstanceOf(UnauthorizedException.class);
        assertThat(activeTokensInSessionOf(first)).isZero();
    }

    @Test
    void revoke_unknownToken_isIgnored() {
        assertThatCode(() -> refreshTokens.revoke("not-a-token")).doesNotThrowAnyException();
    }

    @Test
    void rotateInParallel_withTheSameToken_bothSucceed() throws Exception {
        String first = refreshTokens.issue(user);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CyclicBarrier startTogether = new CyclicBarrier(2);
            Callable<RotatedRefreshToken> rotate = () -> {
                startTogether.await();
                return refreshTokens.rotate(first);
            };
            Future<RotatedRefreshToken> a = pool.submit(rotate);
            Future<RotatedRefreshToken> b = pool.submit(rotate);

            RotatedRefreshToken resultA = a.get(15, TimeUnit.SECONDS);
            RotatedRefreshToken resultB = b.get(15, TimeUnit.SECONDS);

            assertThat(resultA.rawToken()).isNotEqualTo(resultB.rawToken());
            assertThat(activeTokensInSessionOf(first)).isEqualTo(2);
        } finally {
            pool.shutdownNow();
        }
    }

    /**
     * The session has two live tokens (a normal rotation plus a grace-window re-issue). A refresh of one of them is
     * still in progress (its transaction is open) when the user logs out with the other one. The logout must wait for
     * that refresh and then revoke the token it created. Without the family lock it revokes only what it could see
     * when its statement started, and the new token survives.
     */
    @Test
    void logoutWhileAnotherTokenOfTheSessionIsBeingRotated_revokesTheNewToken() throws Exception {
        String first = refreshTokens.issue(user);
        String second = refreshTokens.rotate(first).rawToken();
        String third = refreshTokens.rotate(first).rawToken();
        assertThat(activeTokensInSessionOf(first)).isEqualTo(2);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch rotationStarted = new CountDownLatch(1);
            TransactionTemplate inOneTransaction = new TransactionTemplate(transactionManager);

            Future<?> slowRefresh = pool.submit(() -> inOneTransaction.execute(status -> {
                refreshTokens.rotate(third);
                rotationStarted.countDown();
                pause(700);
                return null;
            }));
            Future<?> logout = pool.submit(() -> {
                rotationStarted.await();
                refreshTokens.revoke(second);
                return null;
            });
            slowRefresh.get(15, TimeUnit.SECONDS);
            logout.get(15, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }

        assertThat(activeTokensInSessionOf(first)).as("no token may survive a logout").isZero();
    }

    @Test
    void purgeExpired_deletesOnlyExpiredTokens() {
        String expired = refreshTokens.issue(user);
        String valid = refreshTokens.issue(user);
        jdbc.update("update refresh_tokens set expires_at = now() - interval '1 day' where token_hash = ?", hash(expired));

        refreshTokens.purgeExpired();

        assertThat(rowCount(expired)).isZero();
        assertThat(rowCount(valid)).isEqualTo(1);
    }

    private static void pause(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    private String revokedReason(String rawToken) {
        return jdbc.queryForObject("select revoked_reason from refresh_tokens where token_hash = ?", String.class, hash(rawToken));
    }

    private UUID familyOf(String rawToken) {
        return jdbc.queryForObject("select family_id from refresh_tokens where token_hash = ?", UUID.class, hash(rawToken));
    }

    private UUID idOf(String rawToken) {
        return jdbc.queryForObject("select id from refresh_tokens where token_hash = ?", UUID.class, hash(rawToken));
    }

    private UUID parentOf(String rawToken) {
        return jdbc.queryForObject("select parent_id from refresh_tokens where token_hash = ?", UUID.class, hash(rawToken));
    }

    private int rowCount(String rawToken) {
        return jdbc.queryForObject("select count(*) from refresh_tokens where token_hash = ?", Integer.class, hash(rawToken));
    }

    private int activeTokensInSessionOf(String rawToken) {
        return jdbc.queryForObject(
                "select count(*) from refresh_tokens where family_id = ? and revoked_at is null",
                Integer.class, familyOf(rawToken));
    }

    private static String hash(String rawToken) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(rawToken.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (java.security.NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
