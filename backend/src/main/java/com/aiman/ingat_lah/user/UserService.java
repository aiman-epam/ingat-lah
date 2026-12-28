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
     * Register for an email whose account is not verified yet: the name and the password hash of this request replace
     * the earlier ones, and the account is returned. The last registration wins, so someone who registered another
     * person's email cannot keep a password on it once the real owner registers. Returns empty, and changes nothing,
     * when there is no such account or it is verified already.
     */
    Optional<UserResponse> replacePendingRegistration(String email, String fullName, String passwordHash);
}
