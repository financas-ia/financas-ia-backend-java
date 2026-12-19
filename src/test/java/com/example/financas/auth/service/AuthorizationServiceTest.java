package com.example.financas.auth.service;

import com.example.financas.user.domain.entity.User;
import com.example.financas.user.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthorizationServiceTest {

    @Mock
    private UserRepository userRepository;
    @InjectMocks
    private AuthorizationService authorizationService;

    @Test
    void loadUserByUsername_unknownEmail_throwsUsernameNotFoundException() {
        when(userRepository.findByEmail("x@x.com")).thenReturn(Optional.empty());
        assertThrows(UsernameNotFoundException.class, () -> authorizationService.loadUserByUsername("x@x.com"));
    }

    @Test
    void loadUserByUsername_existingEmail_returnsUser() {
        User user = new User();
        user.setEmail("a@x.com");
        when(userRepository.findByEmail("a@x.com")).thenReturn(Optional.of(user));
        assertSame(user, authorizationService.loadUserByUsername("a@x.com"));
    }

    @Test
    void authenticate_unknownEmailAndWrongPassword_throwSameBadCredentials() {
        var encoder = new BCryptPasswordEncoder();
        User user = new User();
        user.setEmail("a@x.com");
        user.setPassword(encoder.encode("right"));
        when(userRepository.findByEmail("a@x.com")).thenReturn(Optional.of(user));
        when(userRepository.findByEmail("none@x.com")).thenReturn(Optional.empty());
        var provider = new DaoAuthenticationProvider(authorizationService);
        provider.setPasswordEncoder(encoder);

        var unknown = assertThrows(BadCredentialsException.class,
                () -> provider.authenticate(new UsernamePasswordAuthenticationToken("none@x.com", "right")));
        var wrong = assertThrows(BadCredentialsException.class,
                () -> provider.authenticate(new UsernamePasswordAuthenticationToken("a@x.com", "wrong")));
        assertEquals(unknown.getMessage(), wrong.getMessage());
    }

    @Test
    void loadUserByUsername_oldSubjectWithUppercase_normalizesBeforeLookup() {
        User user = new User();
        user.setEmail("ana@x.com");
        when(userRepository.findByEmail("ana@x.com")).thenReturn(Optional.of(user));
        assertSame(user, authorizationService.loadUserByUsername(" Ana@X.com"));
    }
}
