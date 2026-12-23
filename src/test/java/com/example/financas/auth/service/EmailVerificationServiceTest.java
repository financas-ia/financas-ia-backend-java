package com.example.financas.auth.service;

import com.example.financas.auth.domain.entity.EmailVerificationToken;
import com.example.financas.auth.repository.EmailVerificationTokenRepository;
import com.example.financas.shared.exception.ForbiddenException;
import com.example.financas.shared.exception.dto.BadRequestException;
import com.example.financas.shared.mail.MailService;
import com.example.financas.user.domain.entity.User;
import com.example.financas.user.repository.UserRepository;
import org.apache.commons.codec.digest.DigestUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EmailVerificationServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-20T12:00:00Z");

    @Mock
    private EmailVerificationTokenRepository tokenRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private MailService mailService;
    @Mock
    private PlatformTransactionManager transactionManager;

    private EmailVerificationService service(boolean enabled) {
        return new EmailVerificationService(tokenRepository, userRepository, mailService,
                Clock.fixed(NOW, ZoneOffset.UTC), enabled, transactionManager, Runnable::run);
    }

    private static User user() {
        User user = new User();
        user.setId(UUID.randomUUID());
        user.setEmail("ana@x.com");
        return user;
    }

    private static EmailVerificationToken token(User user, Instant expiresAt) {
        EmailVerificationToken token = new EmailVerificationToken();
        token.setUserId(user.getId());
        token.setExpiresAt(expiresAt);
        return token;
    }

    @Test
    void novaConta_desligada_nasceVerificadaESemToken() {
        User user = user();

        service(false).prepareNewUser(user);

        assertThat(user.getEmailVerifiedAt()).isEqualTo(NOW);
        assertThat(service(false).issueToken(user)).isNull();
        verifyNoInteractions(tokenRepository);
    }

    @Test
    void issueToken_ligada_gravaSoOHashComValidadeDe24h() {
        User user = user();
        service(true).prepareNewUser(user);

        String raw = service(true).issueToken(user);

        ArgumentCaptor<EmailVerificationToken> saved = ArgumentCaptor.forClass(EmailVerificationToken.class);
        verify(tokenRepository).save(saved.capture());
        assertThat(user.getEmailVerifiedAt()).isNull();
        assertThat(saved.getValue().getTokenHash()).isEqualTo(DigestUtils.sha256Hex(raw)).isNotEqualTo(raw);
        assertThat(saved.getValue().getExpiresAt()).isEqualTo(NOW.plus(EmailVerificationService.TOKEN_TTL));
    }

    @Test
    void requireVerified_contaNaoVerificada_soRecusaQuandoLigada() {
        service(false).requireVerified(user());

        assertThatThrownBy(() -> service(true).requireVerified(user()))
                .isInstanceOf(ForbiddenException.class).hasMessage("Email not verified");
    }

    @Test
    void verify_tokenValido_marcaContaEConsomeTokens() {
        User user = user();
        when(tokenRepository.findByTokenHash(DigestUtils.sha256Hex("raw")))
                .thenReturn(Optional.of(token(user, NOW.plusSeconds(1))));
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));

        service(true).verify("raw");

        assertThat(user.getEmailVerifiedAt()).isEqualTo(NOW);
        verify(tokenRepository).deleteAllByUserId(user.getId());
    }

    @Test
    void verify_tokenVencido_retorna400SemAlterarConta() {
        User user = user();
        when(tokenRepository.findByTokenHash(any())).thenReturn(Optional.of(token(user, NOW)));

        assertThatThrownBy(() -> service(true).verify("raw")).isInstanceOf(BadRequestException.class);

        verify(userRepository, never()).save(any());
    }

    @Test
    void resend_contaPendente_trocaOTokenEEnvia() {
        User user = user();
        when(userRepository.findByEmail("ana@x.com")).thenReturn(Optional.of(user));

        service(true).resend(" ANA@x.com ");

        verify(tokenRepository).deleteAllByUserId(user.getId());
        verify(mailService).sendEmailVerificationEmail(org.mockito.ArgumentMatchers.eq("ana@x.com"), any());
    }

    @Test
    void resend_contaVerificadaOuInexistente_naoEnvia() {
        User verified = user();
        verified.setEmailVerifiedAt(NOW);
        when(userRepository.findByEmail("ana@x.com")).thenReturn(Optional.of(verified));
        when(userRepository.findByEmail("nao@x.com")).thenReturn(Optional.empty());

        service(true).resend("ana@x.com");
        service(true).resend("nao@x.com");

        verifyNoInteractions(mailService);
    }
}
