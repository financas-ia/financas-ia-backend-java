package com.example.financas.auth.service;

import com.example.financas.auth.domain.dto.ChangeEmailRequestDTO;
import com.example.financas.auth.domain.dto.ChangePasswordDTO;
import com.example.financas.auth.domain.entity.EmailChangeRequest;
import com.example.financas.auth.repository.EmailChangeRequestRepository;
import com.example.financas.auth.security.AuthAttemptService;
import com.example.financas.config.db.SystemContext;
import com.example.financas.shared.exception.ConflictException;
import com.example.financas.shared.exception.NotFoundException;
import com.example.financas.shared.exception.dto.BadRequestException;
import com.example.financas.shared.mail.MailService;
import com.example.financas.shared.normalization.IdentityNormalizer;
import com.example.financas.user.domain.entity.User;
import com.example.financas.user.repository.UserRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.function.Supplier;

/**
 * Seguranca da conta com o usuario autenticado (#69): 2FA (liga com confirmacao por codigo no e-mail, desliga com a senha),
 * troca de senha e troca de e-mail verificada. Toda acao exige a senha atual; erros de senha passam pelo limitador
 * (escopo ACCOUNT_PASSWORD) e erros de codigo pelo contador de 2FA do usuario.
 * Roda no contexto do usuario (RLS) e abre as transacoes por {@link TransactionTemplate}; e-mails saem depois do commit.
 */
@Service
public class AccountSecurityService {

    static final String WRONG_PASSWORD = "Current password is incorrect";
    static final String INVALID_CODE = "Invalid or expired code";

    private final UserRepository userRepository;
    private final EmailChangeRequestRepository emailChangeRequestRepository;
    private final TwoFactorCodeService twoFactorCodeService;
    private final RefreshTokenService refreshTokenService;
    private final AuthAttemptService authAttemptService;
    private final MailService mailService;
    private final BCryptPasswordEncoder passwordEncoder;
    private final Clock clock;
    private final TransactionTemplate tx;

    public AccountSecurityService(UserRepository userRepository, EmailChangeRequestRepository emailChangeRequestRepository,
                                  TwoFactorCodeService twoFactorCodeService, RefreshTokenService refreshTokenService,
                                  AuthAttemptService authAttemptService, MailService mailService,
                                  BCryptPasswordEncoder passwordEncoder, Clock clock,
                                  PlatformTransactionManager transactionManager) {
        this.userRepository = userRepository;
        this.emailChangeRequestRepository = emailChangeRequestRepository;
        this.twoFactorCodeService = twoFactorCodeService;
        this.refreshTokenService = refreshTokenService;
        this.authAttemptService = authAttemptService;
        this.mailService = mailService;
        this.passwordEncoder = passwordEncoder;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
    }

    // ---- 2FA ----

    /** Passo 1 do enable: valida a senha atual e envia o codigo ao e-mail do usuario. */
    public void requestEnableTwoFactor(User principal, String currentPassword) {
        checkCurrentPassword(principal, currentPassword);
        this.authAttemptService.checkAndRecordCodeRequest(principal.getId());
        this.authAttemptService.assertTwoFactorAllowed(principal.getEmail());
        String code = this.twoFactorCodeService.generateTwoFactorCode();
        inTx(() -> {
            User user = load(principal);
            if (user.isTwoFactorEnabled()) {
                throw new ConflictException("Two-factor authentication is already enabled");
            }
            this.twoFactorCodeService.saveTwoFactorCode(user, code);
            return null;
        });
        try {
            this.twoFactorCodeService.sendTwoFactorCode(principal.getEmail(), code);
        } catch (RuntimeException e) {
            inTx(() -> {
                this.twoFactorCodeService.invalidateCodes(load(principal));
                return null;
            });
            throw e;
        }
    }

    /** Passo 2 do enable: confirma o codigo e liga o 2FA. */
    public void confirmEnableTwoFactor(User principal, String code) {
        this.authAttemptService.assertTwoFactorAllowed(principal.getEmail());
        boolean ok = inTx(() -> {
            User user = load(principal);
            if (user.isTwoFactorEnabled()) {
                throw new ConflictException("Two-factor authentication is already enabled");
            }
            try {
                this.twoFactorCodeService.validTwoFactorCode(user, code);
            } catch (BadCredentialsException e) {
                return false;
            }
            user.setTwoFactorEnabled(true);
            this.userRepository.save(user);
            return true;
        });
        if (!ok) {
            onCodeFailure(principal);
            throw new BadRequestException(INVALID_CODE);
        }
        this.authAttemptService.resetTwoFactorFailures(principal.getEmail());
    }

    public void disableTwoFactor(User principal, String currentPassword) {
        checkCurrentPassword(principal, currentPassword);
        inTx(() -> {
            User user = load(principal);
            if (!user.isTwoFactorEnabled()) {
                throw new ConflictException("Two-factor authentication is not enabled");
            }
            user.setTwoFactorEnabled(false);
            this.userRepository.save(user);
            this.twoFactorCodeService.invalidateCodes(user);
            return null;
        });
    }

    // ---- senha ----

    public void changePassword(User principal, ChangePasswordDTO data) {
        checkCurrentPassword(principal, data.currentPassword());
        if (data.currentPassword().equals(data.newPassword())) {
            throw new BadRequestException("New password must be different from the current password");
        }
        inTx(() -> {
            User user = load(principal);
            user.setPassword(this.passwordEncoder.encode(data.newPassword()));
            this.userRepository.save(user);
            this.refreshTokenService.revokeOthers(user, data.refreshToken());
            return null;
        });
    }

    // ---- e-mail ----

    /** Passo 1: valida a senha, grava o pedido pendente e envia o codigo ao NOVO e-mail. Nada muda em {@code users}. */
    public void requestEmailChange(User principal, ChangeEmailRequestDTO data) {
        checkCurrentPassword(principal, data.currentPassword());
        String newEmail = IdentityNormalizer.normalizeEmail(data.newEmail());
        if (newEmail == null || newEmail.equals(principal.getEmail())) {
            throw new BadRequestException("New email must be different from the current email");
        }
        this.authAttemptService.checkAndRecordCodeRequest(principal.getId());
        assertEmailAvailable(newEmail);
        this.authAttemptService.assertTwoFactorAllowed(principal.getEmail());
        String code = this.twoFactorCodeService.generateTwoFactorCode();
        inTx(() -> {
            User user = load(principal);
            invalidatePendingEmailChanges(user);
            EmailChangeRequest request = new EmailChangeRequest();
            request.setUser(user);
            request.setNewEmail(newEmail);
            request.setCodeHash(this.passwordEncoder.encode(code));
            request.setValid(true);
            request.setExpiresAt(this.twoFactorCodeService.genExpirationTime());
            this.emailChangeRequestRepository.save(request);
            return null;
        });
        try {
            this.mailService.sendEmailChangeCode(newEmail, code);
        } catch (RuntimeException e) {
            inTx(() -> {
                invalidatePendingEmailChanges(load(principal));
                return null;
            });
            throw e;
        }
    }

    /** Passo 2: confirma o codigo enviado ao novo e-mail, troca o e-mail e revoga todas as sessoes. */
    public void confirmEmailChange(User principal, String code) {
        String oldEmail = principal.getEmail();
        this.authAttemptService.assertTwoFactorAllowed(principal.getEmail());
        Pending pending = inTx(() -> {
            User user = load(principal);
            Instant now = Instant.now(clock);
            return this.emailChangeRequestRepository.findByUserAndValidTrue(user).stream()
                    .filter(r -> !r.getExpiresAt().isBefore(now))
                    .filter(r -> this.passwordEncoder.matches(code, r.getCodeHash()))
                    .findFirst()
                    .map(r -> new Pending(r.getId(), r.getNewEmail()))
                    .orElse(null);
        });
        if (pending == null) {
            onCodeFailure(principal);
            throw new BadRequestException(INVALID_CODE);
        }
        assertEmailAvailable(pending.newEmail());
        try {
            inTx(() -> {
                if (this.emailChangeRequestRepository.consume(pending.id(), Instant.now(clock)) != 1) {
                    throw new BadRequestException(INVALID_CODE);
                }
                User user = load(principal);
                user.setEmail(pending.newEmail());
                this.userRepository.saveAndFlush(user);
                // O subject do JWT e o e-mail: os tokens antigos deixam de valer e as sessoes caem.
                this.refreshTokenService.revokeAll(user);
                invalidatePendingEmailChanges(user);
                return null;
            });
        } catch (DataIntegrityViolationException e) {
            throw new ConflictException("Email already used");
        }
        // O contador e chaveado pelo e-mail antigo, que deixou de existir para este usuario.
        this.authAttemptService.resetTwoFactorFailures(oldEmail);
    }

    // ---- internos ----

    private record Pending(java.util.UUID id, String newEmail) {
    }

    /** Confere a senha atual do usuario autenticado (limitador ACCOUNT_PASSWORD); senha errada lanca 400. */
    public void checkCurrentPassword(User principal, String rawPassword) {
        this.authAttemptService.assertAccountPasswordAllowed(principal.getEmail());
        if (rawPassword == null || !this.passwordEncoder.matches(rawPassword, principal.getPassword())) {
            this.authAttemptService.recordAccountPasswordFailure(principal.getEmail());
            throw new BadRequestException(WRONG_PASSWORD);
        }
        this.authAttemptService.resetAccountPasswordFailures(principal.getEmail());
    }

    /** O RLS esconde outros usuarios: a unicidade so e visivel em contexto de sistema, fora de transacao; a constraint cobre a corrida. */
    private void assertEmailAvailable(String email) {
        boolean taken = SystemContext.run("auth:email-unique", () -> this.userRepository.existsByEmail(email));
        if (taken) {
            throw new ConflictException("Email already used");
        }
    }

    /** Codigo errado: conta no contador de 2FA do usuario e, a cada 5 erros, invalida os codigos vigentes. */
    private void onCodeFailure(User principal) {
        int failures = this.authAttemptService.recordTwoFactorFailure(principal.getEmail());
        if (this.authAttemptService.shouldInvalidateCode(failures)) {
            inTx(() -> {
                User user = load(principal);
                this.twoFactorCodeService.invalidateCodes(user);
                invalidatePendingEmailChanges(user);
                return null;
            });
        }
    }

    private void invalidatePendingEmailChanges(User user) {
        List<EmailChangeRequest> pending = this.emailChangeRequestRepository.findByUserAndValidTrue(user);
        pending.forEach(r -> r.setValid(false));
        this.emailChangeRequestRepository.saveAll(pending);
    }

    private User load(User principal) {
        return this.userRepository.findById(principal.getId())
                .orElseThrow(() -> new NotFoundException("User not found"));
    }

    private <T> T inTx(Supplier<T> action) {
        return this.tx.execute(status -> action.get());
    }
}
