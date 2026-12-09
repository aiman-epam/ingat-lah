package com.aiman.ingat_lah.auth;

import com.aiman.ingat_lah.common.exception.BadRequestException;
import com.aiman.ingat_lah.common.exception.ConflictException;
import com.aiman.ingat_lah.common.exception.ResourceNotFoundException;
import com.aiman.ingat_lah.security.AuthUser;
import com.aiman.ingat_lah.security.JwtTokenProvider;
import com.aiman.ingat_lah.user.User;
import com.aiman.ingat_lah.user.UserMapper;
import com.aiman.ingat_lah.user.UserRepository;
import com.aiman.ingat_lah.user.UserResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;

@Slf4j
@Service
@RequiredArgsConstructor
public class AuthServiceImpl implements AuthService {

    // @Size counts characters; BCrypt's limit is bytes, so multi-byte passwords need this extra check.
    private static final int BCRYPT_MAX_BYTES = 72;

    private final UserRepository userRepository;
    private final UserMapper userMapper;
    private final PasswordEncoder passwordEncoder;
    private final AuthenticationManager authenticationManager;
    private final JwtTokenProvider tokenProvider;

    @Override
    @Transactional
    public UserResponse register(RegisterRequest request) {
        if (userRepository.existsByEmail(User.normalizeEmail(request.email()))) {
            throw new ConflictException("Email is already registered");
        }
        if (request.password().getBytes(StandardCharsets.UTF_8).length > BCRYPT_MAX_BYTES) {
            throw new BadRequestException("Password must be at most 72 bytes");
        }

        User user = userMapper.toEntity(request);
        user.setPasswordHash(passwordEncoder.encode(request.password()));
        User saved = userRepository.saveAndFlush(user);

        log.info("Registered user {}", saved.getId());
        return userMapper.toResponse(saved);
    }

    /** Bad credentials throw {@code BadCredentialsException}, which the exception handler turns into a 401. */
    @Override
    @Transactional(readOnly = true)
    public LoginResult login(LoginRequest request) {
        Authentication authentication = authenticationManager.authenticate(
                UsernamePasswordAuthenticationToken.unauthenticated(request.email(), request.password()));
        AuthUser authUser = (AuthUser) authentication.getPrincipal();
        User user = userRepository.findById(authUser.id())
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        log.info("User {} logged in", user.getId());
        return new LoginResult(
                tokenProvider.generateToken(authUser),
                tokenProvider.expiration(),
                userMapper.toResponse(user));
    }
}
