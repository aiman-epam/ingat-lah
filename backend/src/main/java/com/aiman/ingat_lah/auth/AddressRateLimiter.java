package com.aiman.ingat_lah.auth;

import com.aiman.ingat_lah.common.exception.TooManyRequestsException;
import io.github.bucket4j.TimeMeter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.function.UnaryOperator;

/**
 * Limits login and register per client address, much higher than the per-email limit: many people can share one
 * address (an office, a campus, a phone network). It catches one machine trying one password on many emails, which the
 * per-email limit cannot. Login and register have separate counts, so a flood of sign-ups does not block logins.
 * <p>
 * Every request counts and a success does not clear it: an address does not earn its attempts back.
 * <p>
 * The address is {@code request.getRemoteAddr()}. It is the real client only when Tomcat's remote IP valve has
 * replaced it, which happens only for a request from {@code TRUSTED_PROXIES} (see {@code application.yaml}).
 * The log shows the address, which the server's access log holds anyway.
 */
@Component
public class AddressRateLimiter {

    /** The two endpoints. */
    public enum Endpoint { LOGIN, REGISTER }

    private final KeyedRateLimiter limiter;

    @Autowired
    public AddressRateLimiter(LoginRateLimitProperties properties) {
        this(properties, TimeMeter.SYSTEM_MILLISECONDS);
    }

    AddressRateLimiter(LoginRateLimitProperties properties, TimeMeter timeMeter) {
        this.limiter = new KeyedRateLimiter("address", properties.ipAttempts(), properties.window(),
                properties.maxCacheSize(), timeMeter, UnaryOperator.identity());
    }

    /**
     * @throws TooManyRequestsException when this address has no attempts left on this endpoint
     */
    public void consume(Endpoint endpoint, String address) {
        limiter.consume(endpoint + " " + address);
    }

    long trackedAddresses() {
        return limiter.trackedKeys();
    }
}
