package com.aiman.ingat_lah.security;

import com.aiman.ingat_lah.user.User;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * The authenticated principal. At login it carries the password hash for BCrypt to check.
 * When rebuilt from a JWT it has no hash, only the id and email from the token's claims.
 */
public record AuthUser(UUID id, String email, String passwordHash) implements UserDetails {

    public static AuthUser from(User user) {
        return new AuthUser(user.getId(), user.getEmail(), user.getPasswordHash());
    }

    public static AuthUser fromToken(UUID id, String email) {
        return new AuthUser(id, email, null);
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return List.of();
    }

    @Override
    public String getPassword() {
        return passwordHash;
    }

    @Override
    public String getUsername() {
        return email;
    }

    /** Never print the hash. */
    @Override
    public String toString() {
        return "AuthUser[id=" + id + ", email=" + email + "]";
    }
}
