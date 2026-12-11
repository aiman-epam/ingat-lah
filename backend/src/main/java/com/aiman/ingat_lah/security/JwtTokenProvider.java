package com.aiman.ingat_lah.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.MalformedJwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

/**
 * Issues and verifies HMAC-signed access tokens. Subject = user id, plus an email claim.
 * A {@code @Component}, not a {@code @Service}: it runs on every request, and the logging aspect would flood the log.
 */
@Component
public class JwtTokenProvider {

    private static final String EMAIL_CLAIM = "email";

    private final JwtProperties properties;
    private final SecretKey key;
    private final JwtParser parser;

    public JwtTokenProvider(JwtProperties properties) {
        this.properties = properties;
        this.key = toKey(properties.secret());
        this.parser = Jwts.parser()
                .verifyWith(key)
                .requireIssuer(properties.issuer())
                .build();
    }

    public String generateToken(AuthUser user) {
        Instant now = Instant.now();
        return Jwts.builder()
                .subject(user.id().toString())
                .claim(EMAIL_CLAIM, user.email())
                .issuer(properties.issuer())
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(properties.expiration())))
                .signWith(key)
                .compact();
    }

    /**
     * @throws JwtException if the token is malformed, has a bad signature or issuer, or has expired
     */
    public AuthUser parseToken(String token) {
        Claims claims = parser.parseSignedClaims(token).getPayload();
        if (claims.getSubject() == null) {
            throw new MalformedJwtException("Token has no subject");
        }
        return AuthUser.fromToken(UUID.fromString(claims.getSubject()), claims.get(EMAIL_CLAIM, String.class));
    }

    public Duration expiration() {
        return properties.expiration();
    }

    /** Fails at startup, not at first login, if the secret is missing, not Base64, or shorter than 256 bits. */
    private static SecretKey toKey(String secret) {
        try {
            return Keys.hmacShaKeyFor(Decoders.BASE64.decode(secret));
        } catch (RuntimeException ex) {
            throw new IllegalStateException(
                    "app.jwt.secret (JWT_SECRET) must be a Base64-encoded key of at least 256 bits", ex);
        }
    }
}
