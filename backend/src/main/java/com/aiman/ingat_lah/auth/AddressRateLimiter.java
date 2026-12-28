package com.aiman.ingat_lah.auth;

import com.aiman.ingat_lah.common.exception.TooManyRequestsException;
import io.github.bucket4j.TimeMeter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.HexFormat;
import java.util.function.UnaryOperator;

/**
 * Limits login and register per client address, much higher than the per-email limit: many people can share one
 * address (an office, a campus, a phone network). It catches one machine trying one password on many emails, which the
 * per-email limit cannot. Login and register have separate counts, so a flood of sign-ups does not block logins.
 * <p>
 * Every request counts. A successful login gives one attempt back, so honest logins are free and failed ones are not.
 * Nothing ever clears the count, and registering is never refunded.
 * <p>
 * An IPv4 address is counted whole. An IPv6 address is counted by its /64 prefix (the first 64 bits), because one
 * client normally owns a whole /64 and could otherwise use a new address for every request.
 * <p>
 * The address is {@code request.getRemoteAddr()}. It is the real client only when Tomcat's remote IP valve has
 * replaced it, which happens only for a request from {@code TRUSTED_PROXIES} (see {@code application.yaml}).
 * The log shows the address, which the server's access log holds anyway.
 */
@Component
public class AddressRateLimiter {

    /** The endpoints that have their own count. */
    public enum Endpoint { LOGIN, REGISTER, RESEND, VERIFY }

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
        limiter.consume(key(endpoint, address));
    }

    /**
     * Gives one attempt back after a successful login, so people who log in fine do not use up the address's
     * attempts. Only one, and never above the limit: it does not clear what failed attempts used.
     */
    public void refund(Endpoint endpoint, String address) {
        limiter.refund(key(endpoint, address));
    }

    /** The same key for every address that counts as one client: the whole IPv4 address, or the IPv6 /64. */
    static String key(Endpoint endpoint, String address) {
        return endpoint + " " + clientOf(address);
    }

    static String clientOf(String address) {
        if (address == null || !address.contains(":")) {
            return String.valueOf(address);
        }
        try {
            // A literal address, so this does no DNS lookup. An IPv4 address inside IPv6 comes back as IPv4.
            InetAddress parsed = InetAddress.getByName(address);
            if (parsed instanceof Inet6Address) {
                byte[] bytes = parsed.getAddress();
                return HexFormat.of().formatHex(bytes, 0, 8) + "/64";
            }
            return parsed.getHostAddress();
        } catch (UnknownHostException e) {
            return address;
        }
    }

    long trackedAddresses() {
        return limiter.trackedKeys();
    }
}
