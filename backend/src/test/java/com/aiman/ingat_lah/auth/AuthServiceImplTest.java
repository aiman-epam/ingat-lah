package com.aiman.ingat_lah.auth;

import com.aiman.ingat_lah.auth.refresh.RefreshTokenProperties;
import com.aiman.ingat_lah.auth.refresh.RefreshTokenService;
import com.aiman.ingat_lah.auth.refresh.RotatedRefreshToken;
import com.aiman.ingat_lah.common.exception.BadRequestException;
import com.aiman.ingat_lah.auth.verification.EmailVerificationService;
import com.aiman.ingat_lah.common.exception.ForbiddenException;
import com.aiman.ingat_lah.common.exception.TooManyRequestsException;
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
import org.springframework.dao.DataIntegrityViolationException;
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
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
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

    @Mock
    private EmailVerificationService emailVerificationService;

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
                new RefreshTokenProperties(Duration.ofDays(7), Duration.ofSeconds(10)),
                new LoginRateLimiter(new LoginRateLimitProperties(5, 60, Duration.ofMinutes(15), 1000)),
                emailVerificationService);
    }

    private AuthServiceImpl serviceWith(PasswordEncoder encoder) {
        return new AuthServiceImpl(userRepository, userService, new UserMapperImpl(), encoder, authenticationManager,
                tokenProvider, refreshTokenService, new RefreshTokenProperties(Duration.ofDays(7), Duration.ofSeconds(10)),
                new LoginRateLimiter(new LoginRateLimitProperties(5, 60, Duration.ofMinutes(15), 1000)),
                emailVerificationService);
    }

    @Test
    void register_withAVerifiedEmail_changesNothing_sendsNothing_andStillHashesThePassword() {
        when(emailVerificationService.replacePendingRegistration(anyString(), anyString(), anyString()))
                .thenReturn(EmailVerificationService.PendingOutcome.NONE);
        when(userRepository.existsByEmail("aiman@example.com")).thenReturn(true);
        PasswordEncoder spyEncoder = spy(passwordEncoder);
        AuthServiceImpl service = serviceWith(spyEncoder);

        service.register(new RegisterRequest("  Aiman@Example.com ", "supersecret1", "Aiman"));

        verify(spyEncoder).encode("supersecret1");
        verify(userService, never()).create(any(), any());
        verify(emailVerificationService, never()).sendLink(any());
    }

    @Test
    void register_withAnEmailWaitingForItsLink_handsTheNewPasswordHashToTheVerificationService_andCreatesNothing() {
        when(emailVerificationService.replacePendingRegistration(eq("  Aiman@Example.com "), eq("Aiman"), anyString()))
                .thenReturn(EmailVerificationService.PendingOutcome.REPLACED);

        authService.register(new RegisterRequest("  Aiman@Example.com ", "supersecret1", "Aiman"));

        ArgumentCaptor<String> hash = ArgumentCaptor.forClass(String.class);
        verify(emailVerificationService).replacePendingRegistration(anyString(), anyString(), hash.capture());
        assertThat(passwordEncoder.matches("supersecret1", hash.getValue())).isTrue();
        verify(userService, never()).create(any(), any());
        verify(emailVerificationService, never()).sendLink(any());
    }

    @Test
    void register_whenTheMailCapIsReached_answersLikeTheOthers_andCreatesNothing() {
        when(emailVerificationService.replacePendingRegistration(anyString(), anyString(), anyString()))
                .thenReturn(EmailVerificationService.PendingOutcome.CAPPED);

        authService.register(new RegisterRequest("aiman@example.com", "supersecret1", "Aiman"));

        verify(userService, never()).create(any(), any());
        verify(emailVerificationService, never()).sendLink(any());
    }

    @Test
    void register_whenTheEmailIsTakenAtTheSameMoment_answersLikeTheOthers() {
        when(emailVerificationService.replacePendingRegistration(anyString(), anyString(), anyString()))
                .thenReturn(EmailVerificationService.PendingOutcome.NONE);
        when(userService.create(any(User.class), anyString())).thenThrow(new DataIntegrityViolationException("uk_users_email"));

        authService.register(new RegisterRequest("aiman@example.com", "supersecret1", "Aiman"));

        verify(emailVerificationService, never()).sendLink(any());
    }

    @Test
    void register_withAPasswordOver72Bytes_isABadRequest() {
        String longMultiByte = "é".repeat(40); // 40 characters, 80 bytes: BCrypt would reject it

        assertThatThrownBy(() -> authService.register(new RegisterRequest("a@example.com", longMultiByte, "A")))
                .isInstanceOf(BadRequestException.class);
        verify(userService, never()).create(any(), any());
    }

    @Test
    void register_withAFreeEmail_storesAHashNotThePassword_aLowercaseEmail_andSendsTheLink() {
        UserResponse created = new UserResponse(UUID.randomUUID(), "aiman@example.com", "Aiman", Instant.now());
        when(emailVerificationService.replacePendingRegistration(anyString(), anyString(), anyString()))
                .thenReturn(EmailVerificationService.PendingOutcome.NONE);
        when(userService.create(any(User.class), anyString())).thenReturn(created);

        authService.register(new RegisterRequest("  Aiman@Example.com ", "supersecret1", "Aiman"));

        ArgumentCaptor<User> savedUser = ArgumentCaptor.forClass(User.class);
        ArgumentCaptor<String> savedHash = ArgumentCaptor.forClass(String.class);
        verify(userService).create(savedUser.capture(), savedHash.capture());
        assertThat(savedHash.getValue()).startsWith("$2").isNotEqualTo("supersecret1");
        assertThat(passwordEncoder.matches("supersecret1", savedHash.getValue())).isTrue();
        assertThat(savedUser.getValue().getEmail()).isEqualTo("aiman@example.com");
        assertThat(savedUser.getValue().getFullName()).isEqualTo("Aiman");
        assertThat(savedUser.getValue().isEmailVerified()).as("a new account starts unverified").isFalse();
        verify(emailVerificationService).sendLink(created);
    }

    @Test
    void login_withTheRightPasswordButAnUnverifiedEmail_isForbidden_andIssuesNothing() {
        User user = existingUser();
        user.setEmailVerifiedAt(null);
        givenValidCredentialsFor(user);
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));

        assertThatThrownBy(() -> authService.login(new LoginRequest("aiman@example.com", "supersecret1"), "old-refresh"))
                .isInstanceOf(ForbiddenException.class);
        verifyNoInteractions(refreshTokenService);
    }

    @Test
    void login_withTheRightPasswordButAnUnverifiedEmail_givesTheAttemptsBack() {
        User user = existingUser();
        user.setEmailVerifiedAt(null);
        givenValidCredentialsFor(user);
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));
        LoginRequest request = new LoginRequest("aiman@example.com", "supersecret1");

        for (int i = 0; i < 8; i++) {
            assertThatThrownBy(() -> authService.login(request, null)).isInstanceOf(ForbiddenException.class);
        }
    }

    @Test
    void login_withTheWrongPasswordOnAnUnverifiedEmail_isTheSame401AsAnyWrongPassword() {
        when(authenticationManager.authenticate(any())).thenThrow(new BadCredentialsException("Bad credentials"));

        assertThatThrownBy(() -> authService.login(new LoginRequest("aiman@example.com", "wrong-pass"), null))
                .isInstanceOf(BadCredentialsException.class);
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
    void login_afterFiveWrongPasswords_isTooManyRequests_withoutCheckingThePassword() {
        when(authenticationManager.authenticate(any())).thenThrow(new BadCredentialsException("bad"));
        LoginRequest request = new LoginRequest("aiman@example.com", "wrong-pass");
        for (int i = 0; i < 5; i++) {
            assertThatThrownBy(() -> authService.login(request, null)).isInstanceOf(BadCredentialsException.class);
        }

        assertThatThrownBy(() -> authService.login(request, null))
                .isInstanceOf(TooManyRequestsException.class)
                .hasMessage("Too many attempts, try again later");
        // not even a right password gets through while blocked, and BCrypt is not run for it
        verify(authenticationManager, times(5)).authenticate(any());
    }

    @Test
    void login_countsAnEmailOnceWhateverItsCaseAndSpaces() {
        when(authenticationManager.authenticate(any())).thenThrow(new BadCredentialsException("bad"));
        String[] spellings = {"aiman@example.com", " AIMAN@example.com", "Aiman@Example.com ", "aiman@EXAMPLE.com", "  aiman@example.com  "};
        for (String email : spellings) {
            assertThatThrownBy(() -> authService.login(new LoginRequest(email, "wrong-pass"), null))
                    .isInstanceOf(BadCredentialsException.class);
        }

        assertThatThrownBy(() -> authService.login(new LoginRequest("Aiman@example.com", "wrong-pass"), null))
                .isInstanceOf(TooManyRequestsException.class);
    }

    @Test
    void login_blocksAnEmailWithNoAccountTheSameWayAsOneWithAnAccount() {
        // the repository is never asked, so the answer cannot depend on whether the account exists
        when(authenticationManager.authenticate(any())).thenThrow(new BadCredentialsException("bad"));
        for (int i = 0; i < 5; i++) {
            assertThatThrownBy(() -> authService.login(new LoginRequest("nobody@example.com", "wrong-pass"), null))
                    .isInstanceOf(BadCredentialsException.class);
        }

        assertThatThrownBy(() -> authService.login(new LoginRequest("nobody@example.com", "wrong-pass"), null))
                .isInstanceOf(TooManyRequestsException.class)
                .hasMessage("Too many attempts, try again later");
        verifyNoInteractions(userRepository);
    }

    @Test
    void login_blockingOneEmail_doesNotBlockAnother() {
        when(authenticationManager.authenticate(any())).thenThrow(new BadCredentialsException("bad"));
        for (int i = 0; i < 6; i++) {
            try {
                authService.login(new LoginRequest("aiman@example.com", "wrong-pass"), null);
            } catch (RuntimeException expected) {
                // the sixth is the 429
            }
        }

        assertThatThrownBy(() -> authService.login(new LoginRequest("other@example.com", "wrong-pass"), null))
                .isInstanceOf(BadCredentialsException.class);
    }

    @Test
    void login_aSuccessfulLogin_givesTheAttemptsBack() {
        User user = existingUser();
        when(authenticationManager.authenticate(any()))
                .thenThrow(new BadCredentialsException("bad"))
                .thenThrow(new BadCredentialsException("bad"))
                .thenThrow(new BadCredentialsException("bad"))
                .thenThrow(new BadCredentialsException("bad"))
                .thenReturn(UsernamePasswordAuthenticationToken.authenticated(AuthUser.withoutPassword(user), null, List.of()))
                .thenThrow(new BadCredentialsException("bad"));
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));
        when(tokenProvider.generateToken(any(AuthUser.class))).thenReturn("access-jwt");
        when(refreshTokenService.issue(user)).thenReturn("new-refresh");
        LoginRequest request = new LoginRequest("aiman@example.com", "supersecret1");
        for (int i = 0; i < 4; i++) {
            assertThatThrownBy(() -> authService.login(request, null)).isInstanceOf(BadCredentialsException.class);
        }
        authService.login(request, null);

        // five more wrong ones fit again: the fifth is still a 401, not a 429
        for (int i = 0; i < 5; i++) {
            assertThatThrownBy(() -> authService.login(request, null)).isInstanceOf(BadCredentialsException.class);
        }
    }

    @Test
    void login_withParallelWrongPasswords_letsOnlyFiveReachThePasswordCheck() throws Exception {
        when(authenticationManager.authenticate(any())).thenThrow(new BadCredentialsException("bad"));
        int threads = 40;
        AtomicInteger unauthorized = new AtomicInteger();
        AtomicInteger blocked = new AtomicInteger();
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<java.util.concurrent.Future<?>> done = new java.util.ArrayList<>();
            for (int i = 0; i < threads; i++) {
                done.add(pool.submit(() -> {
                    start.await();
                    try {
                        authService.login(new LoginRequest("aiman@example.com", "wrong-pass"), null);
                    } catch (BadCredentialsException e) {
                        unauthorized.incrementAndGet();
                    } catch (TooManyRequestsException e) {
                        blocked.incrementAndGet();
                    }
                    return null;
                }));
            }
            start.countDown();
            for (java.util.concurrent.Future<?> f : done) {
                f.get();
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(unauthorized.get()).isEqualTo(5);
        assertThat(blocked.get()).isEqualTo(threads - 5);
        verify(authenticationManager, times(5)).authenticate(any());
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
        user.setEmailVerifiedAt(Instant.now());
        return user;
    }
}
