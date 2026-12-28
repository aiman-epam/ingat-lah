package com.aiman.ingat_lah.user;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;
import java.util.UUID;

public interface UserRepository extends JpaRepository<User, UUID> {

    /** Expects an already normalized email, see {@link User#normalizeEmail(String)}. */
    Optional<User> findByEmail(String email);

    boolean existsByEmail(String email);

    /** Only the id, so the user is not loaded before the lock: a row loaded earlier could be out of date once locked. */
    @Query("select u.id from User u where u.email = :email")
    Optional<UUID> findIdByEmail(String email);

    /**
     * Locks the row until the transaction ends. Verifying an email and replacing a pending registration both take it,
     * so a link cannot be used in the middle of a password replacement.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.id = :id")
    Optional<User> findByIdForUpdate(UUID id);
}
