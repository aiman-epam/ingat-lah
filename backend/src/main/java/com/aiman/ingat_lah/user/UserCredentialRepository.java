package com.aiman.ingat_lah.user;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

/** Keyed by the user's id. Only login ({@code AuthUserDetailsService}) reads from it, and only register writes to it. */
public interface UserCredentialRepository extends JpaRepository<UserCredential, UUID> {
}
