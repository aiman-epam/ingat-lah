package com.aiman.ingat_lah.user;

import java.util.Optional;
import java.util.UUID;

public interface UserService {

    UserResponse getById(UUID id);

    /**
     * Saves the user and the hash of their password together, or neither. The caller hashes the password first, so the
     * slow BCrypt work does not hold a database transaction. A duplicate email is a unique-key violation.
     */
    UserResponse create(User user, String passwordHash);

    /**
     * The account for this email if it is not verified yet, with its row locked until the caller's transaction ends.
     * Verifying an email and replacing a registration both take this lock, so one cannot run in the middle of the other.
     * Must run inside a transaction.
     */
    Optional<UserResponse> lockPendingByEmail(String email);

    /**
     * Gives an account that is not verified the name and the password hash of a new registration: the last registration
     * wins. The caller has locked the account with {@link #lockPendingByEmail}. Must run inside a transaction.
     */
    void replacePendingRegistration(UUID userId, String fullName, String passwordHash);
}
