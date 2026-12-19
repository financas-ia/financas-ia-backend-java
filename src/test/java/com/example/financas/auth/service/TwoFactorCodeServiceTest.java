package com.example.financas.auth.service;

import com.example.financas.auth.domain.entity.TwoFactorCode;
import com.example.financas.auth.repository.TwoFactorCodeRepository;
import com.example.financas.shared.mail.MailService;
import com.example.financas.user.domain.entity.User;
import com.example.financas.user.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.BadCredentialsException;

import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class TwoFactorCodeServiceTest {

    @Mock
    private UserRepository userRepository;
    @Mock
    private MailService mailService;
    @Mock
    private TwoFactorCodeRepository twoFactorCodeRepository;
    @InjectMocks
    private TwoFactorCodeService service;

    private TwoFactorCode code(Instant expiration) {
        TwoFactorCode c = new TwoFactorCode();
        c.setCode("123456");
        c.setValid(true);
        c.setExpirationTime(expiration);
        return c;
    }

    @Test
    void validTwoFactorCode_validCode_consumesIt() {
        User user = new User();
        TwoFactorCode c = code(Instant.now().plusSeconds(300));
        when(twoFactorCodeRepository.findByCodeAndUserAndValidTrue("123456", user)).thenReturn(Optional.of(c));

        service.validTwoFactorCode(user, "123456");

        assertFalse(c.isValid());
        verify(twoFactorCodeRepository).save(c);
    }

    @Test
    void validTwoFactorCode_unknownAndExpiredCodes_throwSameBadCredentials() {
        User user = new User();
        when(twoFactorCodeRepository.findByCodeAndUserAndValidTrue("000000", user)).thenReturn(Optional.empty());
        when(twoFactorCodeRepository.findByCodeAndUserAndValidTrue("123456", user))
                .thenReturn(Optional.of(code(Instant.now().minusSeconds(1))));

        var wrong = assertThrows(BadCredentialsException.class, () -> service.validTwoFactorCode(user, "000000"));
        var expired = assertThrows(BadCredentialsException.class, () -> service.validTwoFactorCode(user, "123456"));

        assertEquals(wrong.getMessage(), expired.getMessage());
        verify(twoFactorCodeRepository, never()).save(any());
    }

    @Test
    void validTwoFactorCode_alreadyUsedCode_throwsSameBadCredentials() {
        User user = new User();
        TwoFactorCode c = code(Instant.now().plusSeconds(300));
        when(twoFactorCodeRepository.findByCodeAndUserAndValidTrue("123456", user))
                .thenReturn(Optional.of(c), Optional.empty());
        when(twoFactorCodeRepository.findByCodeAndUserAndValidTrue("000000", user)).thenReturn(Optional.empty());

        service.validTwoFactorCode(user, "123456");
        var used = assertThrows(BadCredentialsException.class, () -> service.validTwoFactorCode(user, "123456"));
        var unknown = assertThrows(BadCredentialsException.class, () -> service.validTwoFactorCode(user, "000000"));

        assertEquals(unknown.getMessage(), used.getMessage());
    }
}
