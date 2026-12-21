package com.example.financas.auth.service;

import com.example.financas.auth.domain.entity.TwoFactorCode;
import com.example.financas.auth.repository.TwoFactorCodeRepository;
import com.example.financas.shared.mail.MailService;
import com.example.financas.user.domain.entity.User;
import com.example.financas.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class TwoFactorCodeServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-19T12:00:00Z");

    @Mock
    private UserRepository userRepository;
    @Mock
    private MailService mailService;
    @Mock
    private TwoFactorCodeRepository twoFactorCodeRepository;

    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(4);
    private TwoFactorCodeService service;

    @BeforeEach
    void setUp() {
        service = new TwoFactorCodeService(userRepository, mailService, twoFactorCodeRepository, encoder,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private TwoFactorCode code(String plain, Instant expiration) {
        TwoFactorCode c = new TwoFactorCode();
        c.setId(7L);
        c.setCode(encoder.encode(plain));
        c.setValid(true);
        c.setExpirationTime(expiration);
        return c;
    }

    @Test
    void saveTwoFactorCode_storesBcryptHashAndInvalidatesPreviousCodes() {
        User user = new User();
        TwoFactorCode old = code("111111", NOW.plusSeconds(60));
        when(twoFactorCodeRepository.findByUserAndValidTrue(user)).thenReturn(List.of(old));

        service.saveTwoFactorCode(user, "123456");

        assertFalse(old.isValid());
        ArgumentCaptor<TwoFactorCode> saved = ArgumentCaptor.forClass(TwoFactorCode.class);
        verify(twoFactorCodeRepository).save(saved.capture());
        assertNotEquals("123456", saved.getValue().getCode());
        assertTrue(encoder.matches("123456", saved.getValue().getCode()));
        assertTrue(saved.getValue().isValid());
        assertEquals(NOW.plusSeconds(600), saved.getValue().getExpirationTime());
    }

    @Test
    void validTwoFactorCode_validCode_consumesIt() {
        User user = new User();
        TwoFactorCode c = code("123456", NOW.plusSeconds(300));
        when(twoFactorCodeRepository.findByUserAndValidTrue(user)).thenReturn(List.of(c));
        when(twoFactorCodeRepository.consume(7L, NOW)).thenReturn(1);

        service.validTwoFactorCode(user, "123456");

        verify(twoFactorCodeRepository).consume(7L, NOW);
    }

    @Test
    void validTwoFactorCode_codeConsumedByConcurrentRequest_throwsBadCredentials() {
        User user = new User();
        TwoFactorCode c = code("123456", NOW.plusSeconds(300));
        when(twoFactorCodeRepository.findByUserAndValidTrue(user)).thenReturn(List.of(c));
        when(twoFactorCodeRepository.consume(7L, NOW)).thenReturn(0);

        var ex = assertThrows(BadCredentialsException.class, () -> service.validTwoFactorCode(user, "123456"));

        assertEquals(TwoFactorCodeService.INVALID_CODE_MESSAGE, ex.getMessage());
    }

    @Test
    void validTwoFactorCode_wrongAndExpiredCodes_throwSameBadCredentials() {
        User user = new User();
        when(twoFactorCodeRepository.findByUserAndValidTrue(user))
                .thenReturn(List.of(code("123456", NOW.plusSeconds(300))))
                .thenReturn(List.of(code("123456", NOW.minusSeconds(1))));

        var wrong = assertThrows(BadCredentialsException.class, () -> service.validTwoFactorCode(user, "000000"));
        var expired = assertThrows(BadCredentialsException.class, () -> service.validTwoFactorCode(user, "123456"));

        assertEquals(wrong.getMessage(), expired.getMessage());
        verify(twoFactorCodeRepository, never()).consume(any(), any());
    }

    @Test
    void validTwoFactorCode_noValidCode_throwsSameBadCredentials() {
        User user = new User();
        when(twoFactorCodeRepository.findByUserAndValidTrue(user)).thenReturn(List.of());

        var ex = assertThrows(BadCredentialsException.class, () -> service.validTwoFactorCode(user, "123456"));

        assertEquals(TwoFactorCodeService.INVALID_CODE_MESSAGE, ex.getMessage());
    }

    @Test
    void validTwoFactorCode_legacyPlainTextCode_doesNotValidate() {
        User user = new User();
        TwoFactorCode legacy = new TwoFactorCode();
        legacy.setCode("123456");
        legacy.setValid(true);
        legacy.setExpirationTime(NOW.plusSeconds(300));
        when(twoFactorCodeRepository.findByUserAndValidTrue(user)).thenReturn(List.of(legacy));

        assertThrows(BadCredentialsException.class, () -> service.validTwoFactorCode(user, "123456"));
    }

    @Test
    void invalidateCodes_marksAllValidCodesAsInvalid() {
        User user = new User();
        TwoFactorCode a = code("111111", NOW.plusSeconds(60));
        when(twoFactorCodeRepository.findByUserAndValidTrue(user)).thenReturn(List.of(a));

        service.invalidateCodes(user);

        assertFalse(a.isValid());
        verify(twoFactorCodeRepository).saveAll(List.of(a));
    }

    @Test
    void generateTwoFactorCode_returnsSixDigits() {
        assertTrue(service.generateTwoFactorCode().matches("\\d{6}"));
    }
}
