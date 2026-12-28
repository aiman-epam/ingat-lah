package com.aiman.ingat_lah.user;

import com.aiman.ingat_lah.common.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class UserServiceImpl implements UserService {

    private final UserRepository userRepository;
    private final UserCredentialRepository credentialRepository;
    private final UserMapper userMapper;

    @Override
    @Transactional(readOnly = true)
    public UserResponse getById(UUID id) {
        User user = userRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        return userMapper.toResponse(user);
    }

    @Override
    @Transactional
    public UserResponse create(User user, String passwordHash) {
        User saved = userRepository.saveAndFlush(user);
        credentialRepository.save(new UserCredential(saved.getId(), passwordHash));
        return userMapper.toResponse(saved);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<UserResponse> lockPendingByEmail(String email) {
        return userRepository.findIdByEmail(User.normalizeEmail(email))
                .flatMap(userRepository::findByIdForUpdate)
                .filter(user -> !user.isEmailVerified())
                .map(userMapper::toResponse);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void replacePendingRegistration(UUID userId, String fullName, String passwordHash) {
        User user = userRepository.findById(userId).orElseThrow();
        user.setFullName(fullName);
        credentialRepository.findById(userId)
                .orElseThrow(() -> new IllegalStateException("A user has no credential: " + userId))
                .changePasswordHash(passwordHash);
    }
}
