package com.aiman.ingat_lah.auth;

import com.aiman.ingat_lah.auth.refresh.RefreshTokenProperties;
import com.aiman.ingat_lah.auth.refresh.RefreshTokenService;
import com.aiman.ingat_lah.auth.refresh.RotatedRefreshToken;
import com.aiman.ingat_lah.common.exception.BadRequestException;
import com.aiman.ingat_lah.common.exception.ConflictException;
import com.aiman.ingat_lah.common.exception.ResourceNotFoundException;
import com.aiman.ingat_lah.common.exception.UnauthorizedException;
import com.aiman.ingat_lah.security.AuthUser;
import com.aiman.ingat_lah.security.JwtTokenProvider;
import com.aiman.ingat_lah.user.User;
import com.aiman.ingat_lah.user.UserMapper;
import com.aiman.ingat_lah.user.UserRepository;
import com.aiman.ingat_lah.user.UserResponse;
import com.aiman.ingat_lah.user.UserService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;

@Slf4j
@Service
@RequiredArgsConstructor
public class AuthServiceImpl implements AuthService {

    // @Size counts characters; BCrypt's limit is bytes, so multi-byte passwords need this extra check.
    private static final int BCRYPT_MAX_BYTES = 72;

    private final UserRepository userRepository;
    private final UserService userService;
    private final UserMapper userMapper;
    private final PasswordEncoder passwordEncoder;
    private final AuthenticationManager authenticationManager;
    private final JwtTokenProvider tokenProvider;
    private final RefreshTokenService refreshTokenService;
    private final RefreshTokenProperties refreshTokenProperties;
    private final LoginRateLimiter loginRateLimiter;

    /**
     * Not transactional: BCrypt takes about 100 ms of CPU, and a transaction would hold a database connection for all of
     * it. {@code UserService.create} saves the user and the hash in its own short transaction. If two requests race
     * past the existence check, the unique key still rejects the second one and the exception handler turns it into a 409.
     */
    @Override
    public UserResponse register(RegisterRequest request) {
        if (userRepository.existsByEmail(User.normalizeEmail(request.email()))) {
            throw new ConflictException("Email is already registered");
        }
        if (request.password().getBytes(StandardCharsets.UTF_8).length > BCRYPT_MAX_BYTES) {
            throw new BadRequestException("Password must be at most 72 bytes");
        }

        String passwordHash = passwordEncoder.encode(request.password());
        UserResponse created = userService.create(userMapper.toEntity(request), passwordHash);

        log.info("Registered user {}", created.id());
        return created;
    }

    /**
     * Bad credentials throw {@code BadCredentialsException}, which the exception handler turns into a 401.
     * An attempt is taken from the email's limit before the password is checked, so an email with none left gets a 429
     * whether or not the account exists. A successful login gives the attempts back.
     * Not transactional, for the same reason as {@link #register}: the password check must not hold a connection.
     */
    @Override
    public LoginResult login(LoginRequest request, String previousRefreshToken) {
        loginRateLimiter.consume(request.email());
        Authentication authentication = authenticationManager.authenticate(
                UsernamePasswordAuthenticationToken.unauthenticated(
                        request.email(), request.password()
                ));

        loginRateLimiter.reset(request.email());
        AuthUser authUser = (AuthUser) authentication.getPrincipal();
        User user = userRepository.findById(authUser.id())
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        if (StringUtils.hasText(previousRefreshToken)) {
            refreshTokenService.revoke(previousRefreshToken);
        }
        String refreshToken = refreshTokenService.issue(user);
        log.info("User {} logged in", user.getId());
        return toLoginResult(user, refreshToken);
    }

    /** Not transactional itself: {@code rotate} runs its own transaction so a reuse-triggered revocation is committed. */
    @Override
    public LoginResult refresh(String refreshToken) {
        if (!StringUtils.hasText(refreshToken)) {
            throw new UnauthorizedException("Refresh token is missing");
        }
        RotatedRefreshToken rotated = refreshTokenService.rotate(refreshToken);
        return toLoginResult(rotated.user(), rotated.rawToken());
    }

    @Override
    public void logout(String refreshToken) {
        if (StringUtils.hasText(refreshToken)) {
            refreshTokenService.revoke(refreshToken);
        }
    }

    private LoginResult toLoginResult(User user, String refreshToken) {
        return new LoginResult(
                tokenProvider.generateToken(AuthUser.withoutPassword(user)),
                tokenProvider.expiration(),
                refreshToken,
                refreshTokenProperties.expiration(),
                userMapper.toResponse(user));
    }
}
