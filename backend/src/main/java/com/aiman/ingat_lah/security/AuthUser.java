package com.aiman.ingat_lah.security;

import com.aiman.ingat_lah.user.User;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * The authenticated principal. At login ({@link #forLogin}) it carries the password hash for BCrypt to check.
 * Everywhere else it has no hash: {@link #withoutPassword} and {@link #fromToken} only know the id and email.
 */
public record AuthUser(UUID id, String email, String passwordHash) implements UserDetails {

    public static AuthUser forLogin(User user, String passwordHash) {
        return new AuthUser(user.getId(), user.getEmail(), passwordHash);
    }

    /** Without the hash: for issuing tokens. It cannot log anyone in, because there is nothing to check a password against. */
    public static AuthUser withoutPassword(User user) {
        return new AuthUser(user.getId(), user.getEmail(), null);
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
