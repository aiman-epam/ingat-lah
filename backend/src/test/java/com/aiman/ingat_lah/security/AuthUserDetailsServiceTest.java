package com.aiman.ingat_lah.security;

import com.aiman.ingat_lah.user.User;
import com.aiman.ingat_lah.user.UserCredential;
import com.aiman.ingat_lah.user.UserCredentialRepository;
import com.aiman.ingat_lah.user.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthUserDetailsServiceTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private UserCredentialRepository credentialRepository;

    @InjectMocks
    private AuthUserDetailsService userDetailsService;

    @Test
    void aKnownUser_isReturnedWithTheirHash_andTheEmailIsNormalized() {
        User user = user();
        when(userRepository.findByEmail("aiman@example.com")).thenReturn(Optional.of(user));
        when(credentialRepository.findById(user.getId())).thenReturn(Optional.of(new UserCredential(user.getId(), "the-hash")));

        UserDetails details = userDetailsService.loadUserByUsername("  Aiman@Example.com ");

        assertThat(details.getUsername()).isEqualTo("aiman@example.com");
        assertThat(details.getPassword()).isEqualTo("the-hash");
    }

    @Test
    void anUnknownEmail_isUnknown_andNoCredentialIsLookedUp() {
        when(userRepository.findByEmail("nobody@example.com")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> userDetailsService.loadUserByUsername("nobody@example.com"))
                .isInstanceOf(UsernameNotFoundException.class);
        verifyNoInteractions(credentialRepository);
    }

    @Test
    void aUserWithoutACredential_isUnknown_notAServerError() {
        User user = user();
        when(userRepository.findByEmail("aiman@example.com")).thenReturn(Optional.of(user));
        when(credentialRepository.findById(user.getId())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> userDetailsService.loadUserByUsername("aiman@example.com"))
                .isInstanceOf(UsernameNotFoundException.class);
    }

    private static User user() {
        User user = new User();
        user.setEmail("aiman@example.com");
        user.setFullName("Aiman");
        return user;
    }
}
