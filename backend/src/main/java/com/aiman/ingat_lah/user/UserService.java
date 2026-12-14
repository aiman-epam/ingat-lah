package com.aiman.ingat_lah.user;

import java.util.UUID;

public interface UserService {

    UserResponse getById(UUID id);

    /**
     * Saves the user and the hash of their password together, or neither. The caller hashes the password first, so the
     * slow BCrypt work does not hold a database transaction. A duplicate email is a unique-key violation.
     */
    UserResponse create(User user, String passwordHash);
}
