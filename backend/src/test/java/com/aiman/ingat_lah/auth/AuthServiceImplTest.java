package com.aiman.ingat_lah.auth;

import com.aiman.ingat_lah.auth.refresh.RefreshTokenProperties;
import com.aiman.ingat_lah.auth.refresh.RefreshTokenService;
import com.aiman.ingat_lah.auth.refresh.RotatedRefreshToken;
import com.aiman.ingat_lah.common.exception.BadRequestException;
import com.aiman.ingat_lah.common.exception.ConflictException;
import com.aiman.ingat_lah.common.exception.UnauthorizedException;
import com.aiman.ingat_lah.security.AuthUser;
import com.aiman.ingat_lah.security.JwtTokenProvider;
import com.aiman.ingat_lah.user.User;
import com.aiman.ingat_lah.user.UserMapperImpl;
import com.aiman.ingat_lah.user.UserRepository;
import com.aiman.ingat_lah.user.UserResponse;
import com.aiman.ingat_lah.user.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthServiceImplTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private UserService userService;

    @Mock
    private AuthenticationManager authenticationManager;

    @Mock
    private JwtTokenProvider tokenProvider;

    @Mock
    private RefreshTokenService refreshTokenService;

    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    private AuthServiceImpl authService;

    @BeforeEach
    void setUp() {
        authService = new AuthServiceImpl(
                userRepository,
                userService,
                new UserMapperImpl(),
                passwordEncoder,
                authenticationManager,
                tokenProvider,
                refreshTokenService,
                new RefreshTokenProperties(Duration.ofDays(7), Duration.ofSeconds(10)));
    }

    @Test
    void register_withAnEmailThatIsTaken_isAConflict_evenWithDifferentCaseAndSpaces() {
        when(userRepository.existsByEmail("aiman@example.com")).thenReturn(true);

        assertThatThrownBy(() -> authService.register(new RegisterRequest("  Aiman@Example.com ", "supersecret1", "Aiman")))
                .isInstanceOf(ConflictException.class);
        verify(userService, never()).create(any(), any());
    }

    @Test
    void register_withAPasswordOver72Bytes_isABadRequest() {
        String longMultiByte = "é".repeat(40); // 40 characters, 80 bytes: BCrypt would reject it

        assertThatThrownBy(() -> authService.register(new RegisterRequest("a@example.com", longMultiByte, "A")))
                .isInstanceOf(BadRequestException.class);
        verify(userService, never()).create(any(), any());
    }

    @Test
    void register_storesAHashNotThePassword_andALowercaseEmail() {
        UserResponse created = new UserResponse(UUID.randomUUID(), "aiman@example.com", "Aiman", Instant.now());
        when(userService.create(any(User.class), anyString())).thenReturn(created);

        UserResponse response = authService.register(new RegisterRequest("  Aiman@Example.com ", "supersecret1", "Aiman"));

        ArgumentCaptor<User> savedUser = ArgumentCaptor.forClass(User.class);
        ArgumentCaptor<String> savedHash = ArgumentCaptor.forClass(String.class);
        verify(userService).create(savedUser.capture(), savedHash.capture());
        assertThat(savedHash.getValue()).startsWith("$2").isNotEqualTo("supersecret1");
        assertThat(passwordEncoder.matches("supersecret1", savedHash.getValue())).isTrue();
        assertThat(savedUser.getValue().getEmail()).isEqualTo("aiman@example.com");
        assertThat(savedUser.getValue().getFullName()).isEqualTo("Aiman");
        assertThat(response).isSameAs(created);
    }

    @Test
    void login_issuesTokens_afterRevokingThePreviousSession() {
        User user = existingUser();
        givenValidCredentialsFor(user);
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));
        when(tokenProvider.generateToken(any(AuthUser.class))).thenReturn("access-jwt");
        when(tokenProvider.expiration()).thenReturn(Duration.ofMinutes(15));
        when(refreshTokenService.issue(user)).thenReturn("new-refresh");

        LoginResult result = authService.login(new LoginRequest("aiman@example.com", "supersecret1"), "old-refresh");

        assertThat(result.accessToken()).isEqualTo("access-jwt");
        assertThat(result.refreshToken()).isEqualTo("new-refresh");
        assertThat(result.accessTokenExpiresIn()).isEqualTo(Duration.ofMinutes(15));
        assertThat(result.refreshTokenExpiresIn()).isEqualTo(Duration.ofDays(7));
        assertThat(result.user().email()).isEqualTo("aiman@example.com");
        InOrder order = inOrder(refreshTokenService);
        order.verify(refreshTokenService).revoke("old-refresh");
        order.verify(refreshTokenService).issue(user);
    }

    @Test
    void login_withoutAPreviousSession_revokesNothing() {
        User user = existingUser();
        givenValidCredentialsFor(user);
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));
        when(tokenProvider.generateToken(any(AuthUser.class))).thenReturn("access-jwt");
        when(refreshTokenService.issue(user)).thenReturn("new-refresh");

        authService.login(new LoginRequest("aiman@example.com", "supersecret1"), null);

        verify(refreshTokenService, never()).revoke(any());
    }

    @Test
    void login_withBadCredentials_issuesNothing_andKeepsThePreviousSession() {
        when(authenticationManager.authenticate(any())).thenThrow(new BadCredentialsException("bad"));

        assertThatThrownBy(() -> authService.login(new LoginRequest("aiman@example.com", "wrong-pass"), "old-refresh"))
                .isInstanceOf(BadCredentialsException.class);
        verifyNoInteractions(refreshTokenService);
    }

    @Test
    void refresh_withoutAToken_isUnauthorized() {
        assertThatThrownBy(() -> authService.refresh(null))
                .isInstanceOf(UnauthorizedException.class).hasMessage("Refresh token is missing");
        assertThatThrownBy(() -> authService.refresh("  "))
                .isInstanceOf(UnauthorizedException.class);
        verifyNoInteractions(refreshTokenService);
    }

    @Test
    void refresh_returnsNewTokensForTheTokenOwner() {
        User user = existingUser();
        when(refreshTokenService.rotate("old-refresh")).thenReturn(new RotatedRefreshToken("new-refresh", user));
        when(tokenProvider.generateToken(any(AuthUser.class))).thenReturn("access-jwt");

        LoginResult result = authService.refresh("old-refresh");

        assertThat(result.refreshToken()).isEqualTo("new-refresh");
        assertThat(result.accessToken()).isEqualTo("access-jwt");
        assertThat(result.user().id()).isEqualTo(user.getId());
    }

    @Test
    void logout_revokesTheSession_butIgnoresAMissingToken() {
        authService.logout("some-refresh");
        authService.logout(null);
        authService.logout("");

        verify(refreshTokenService).revoke("some-refresh");
        verify(refreshTokenService, never()).revoke(null);
        verify(refreshTokenService, never()).revoke("");
    }

    private void givenValidCredentialsFor(User user) {
        when(authenticationManager.authenticate(any())).thenReturn(
                UsernamePasswordAuthenticationToken.authenticated(AuthUser.withoutPassword(user), null, List.of()));
    }

    private static User existingUser() {
        User user = new User();
        user.setEmail("aiman@example.com");
        user.setFullName("Aiman");
        return user;
    }
}
