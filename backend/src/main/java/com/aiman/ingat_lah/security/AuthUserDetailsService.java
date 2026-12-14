package com.aiman.ingat_lah.security;

import com.aiman.ingat_lah.user.User;
import com.aiman.ingat_lah.user.UserCredentialRepository;
import com.aiman.ingat_lah.user.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Component;

/**
 * Used only at login, by the {@code DaoAuthenticationProvider}. Requests with a JWT never hit the database here.
 * This is the one place that reads the password hash.
 */
@Component
@RequiredArgsConstructor
public class AuthUserDetailsService implements UserDetailsService {

    private final UserRepository userRepository;
    private final UserCredentialRepository credentialRepository;

    @Override
    public UserDetails loadUserByUsername(String email) {
        User user = userRepository.findByEmail(User.normalizeEmail(email))
                .orElseThrow(() -> new UsernameNotFoundException("User not found"));
        // Every user has a credential (V5 copied them all, register writes one). If not, treat it as an unknown user.
        return credentialRepository.findById(user.getId())
                .map(credential -> AuthUser.forLogin(user, credential.getPasswordHash()))
                .orElseThrow(() -> new UsernameNotFoundException("User not found"));
    }
}
