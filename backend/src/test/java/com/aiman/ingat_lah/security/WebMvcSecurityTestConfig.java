package com.aiman.ingat_lah.security;

import com.aiman.ingat_lah.TestJwtSecrets;
import jakarta.servlet.http.Cookie;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.test.context.DynamicPropertyRegistrar;

import java.util.UUID;

/**
 * For {@code @WebMvcTest}: the app's real security chain (JWT cookie filter, CSRF, ResponseUtil 401/403),
 * so controller tests see the same status codes and bodies as production.
 * Login isn't under test here, so the user lookup is a stub.
 * <p>
 * {@code @ConfigurationPropertiesScan} doesn't run in slice tests, so the properties are enabled here.
 */
@TestConfiguration(proxyBeanMethods = false)
@EnableConfigurationProperties({JwtProperties.class, CookieProperties.class})
@Import({
        SecurityConfig.class,
        JwtTokenProvider.class,
        RestAuthenticationEntryPoint.class,
        RestAccessDeniedHandler.class
})
public class WebMvcSecurityTestConfig {

    @Bean
    DynamicPropertyRegistrar jwtSecretRegistrar() {
        return TestJwtSecrets.randomSecretRegistrar();
    }

    @Bean
    UserDetailsService userDetailsService() {
        return username -> {
            throw new UsernameNotFoundException(username);
        };
    }

    /** The cookie a logged-in browser would send. */
    public static Cookie accessTokenCookie(JwtTokenProvider tokenProvider, UUID userId) {
        String token = tokenProvider.generateToken(AuthUser.fromToken(userId, "user@example.com"));
        return new Cookie(AuthCookieManager.ACCESS_TOKEN_COOKIE, token);
    }
}
