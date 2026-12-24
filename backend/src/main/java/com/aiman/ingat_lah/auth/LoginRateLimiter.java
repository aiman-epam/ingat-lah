package com.aiman.ingat_lah.auth;

import com.aiman.ingat_lah.common.exception.TooManyRequestsException;
import com.aiman.ingat_lah.user.User;
import io.github.bucket4j.TimeMeter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Limits login attempts per email, so BCrypt's speed is not the limit on password guessing.
 * <p>
 * The key is whatever email was sent, trimmed and lower-cased, whether or not an account exists, so the answer never
 * tells the two apart. {@link AddressRateLimiter} is the second layer, per client address.
 * <p>
 * A plain {@code @Component}, not a {@code @Service}, so the logging aspect does not log its calls. The log shows a
 * short fingerprint of the email, never the email or a password.
 */
@Component
public class LoginRateLimiter {

    private final KeyedRateLimiter limiter;

    @Autowired
    public LoginRateLimiter(LoginRateLimitProperties properties) {
        this(properties, TimeMeter.SYSTEM_MILLISECONDS);
    }

    LoginRateLimiter(LoginRateLimitProperties properties, TimeMeter timeMeter) {
        this.limiter = new KeyedRateLimiter("login email", properties.attempts(), properties.window(),
                properties.maxCacheSize(), timeMeter, LoginRateLimiter::fingerprint);
    }

    /**
     * Takes one attempt for this email, before the password is checked.
     *
     * @throws TooManyRequestsException when the email has no attempts left
     */
    public void consume(String email) {
        limiter.consume(User.normalizeEmail(email));
    }

    /** A successful login gives the email all its attempts back. */
    public void reset(String email) {
        limiter.reset(User.normalizeEmail(email));
    }

    long trackedEmails() {
        return limiter.trackedKeys();
    }

    /** Lets the log show that blocks are for one account, without writing the email to it. */
    private static String fingerprint(String key) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash, 0, 4);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
