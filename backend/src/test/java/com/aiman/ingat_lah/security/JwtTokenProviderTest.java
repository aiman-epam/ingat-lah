package com.aiman.ingat_lah.security;

import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.MalformedJwtException;
import org.junit.jupiter.api.Test;

import javax.crypto.SecretKey;
import java.time.Duration;
import java.util.Base64;
import java.util.Date;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtTokenProviderTest {

    private static final String ISSUER = "ingat-lah";

    private final SecretKey key = Jwts.SIG.HS256.key().build();
    private final JwtTokenProvider provider = providerWith(key, Duration.ofMinutes(15), ISSUER);

    @Test
    void aGeneratedToken_isParsedBackToTheSameUser() {
        AuthUser user = new AuthUser(UUID.randomUUID(), "aiman@example.com", "never-in-the-token");

        AuthUser parsed = provider.parseToken(provider.generateToken(user));

        assertThat(parsed.id()).isEqualTo(user.id());
        assertThat(parsed.email()).isEqualTo("aiman@example.com");
        assertThat(parsed.passwordHash()).isNull();
    }

    @Test
    void anExpiredToken_isRejected() {
        JwtTokenProvider expiredIssuer = providerWith(key, Duration.ofSeconds(-10), ISSUER);
        String token = expiredIssuer.generateToken(new AuthUser(UUID.randomUUID(), "a@example.com", null));

        assertThatThrownBy(() -> provider.parseToken(token)).isInstanceOf(io.jsonwebtoken.ExpiredJwtException.class);
    }

    @Test
    void aTokenSignedWithAnotherKey_isRejected() {
        JwtTokenProvider stranger = providerWith(Jwts.SIG.HS256.key().build(), Duration.ofMinutes(15), ISSUER);
        String token = stranger.generateToken(new AuthUser(UUID.randomUUID(), "a@example.com", null));

        assertThatThrownBy(() -> provider.parseToken(token)).isInstanceOf(JwtException.class);
    }

    @Test
    void aTokenFromAnotherIssuer_isRejected() {
        JwtTokenProvider otherIssuer = providerWith(key, Duration.ofMinutes(15), "someone-else");
        String token = otherIssuer.generateToken(new AuthUser(UUID.randomUUID(), "a@example.com", null));

        assertThatThrownBy(() -> provider.parseToken(token)).isInstanceOf(JwtException.class);
    }

    @Test
    void anUnsignedToken_isRejected() {
        String unsigned = Jwts.builder()
                .subject(UUID.randomUUID().toString())
                .issuer(ISSUER)
                .expiration(inTheFuture())
                .compact();

        assertThatThrownBy(() -> provider.parseToken(unsigned)).isInstanceOf(JwtException.class);
    }

    @Test
    void aSignedTokenWithoutASubject_isRejectedAsMalformed_notANullPointer() {
        String token = Jwts.builder().issuer(ISSUER).expiration(inTheFuture()).signWith(key).compact();

        assertThatThrownBy(() -> provider.parseToken(token)).isInstanceOf(MalformedJwtException.class);
    }

    @Test
    void aSubjectThatIsNotAUuid_isRejected() {
        String token = Jwts.builder().subject("not-a-uuid").issuer(ISSUER).expiration(inTheFuture()).signWith(key).compact();

        assertThatThrownBy(() -> provider.parseToken(token)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aSecretShorterThan256Bits_stopsTheApplication() {
        String shortSecret = Base64.getEncoder().encodeToString(new byte[16]);

        assertThatThrownBy(() -> new JwtTokenProvider(new JwtProperties(shortSecret, Duration.ofMinutes(15), ISSUER)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("at least 256 bits");
    }

    @Test
    void aSecretThatIsNotBase64_stopsTheApplication() {
        assertThatThrownBy(() -> new JwtTokenProvider(new JwtProperties("%%% not base64 %%%", Duration.ofMinutes(15), ISSUER)))
                .isInstanceOf(IllegalStateException.class);
    }

    private static JwtTokenProvider providerWith(SecretKey key, Duration expiration, String issuer) {
        String secret = Base64.getEncoder().encodeToString(key.getEncoded());
        return new JwtTokenProvider(new JwtProperties(secret, expiration, issuer));
    }

    private static Date inTheFuture() {
        return new Date(System.currentTimeMillis() + 60_000);
    }
}
