package com.example.financas.user.service;

import com.example.financas.auth.domain.entity.EmailChangeRequest;
import com.example.financas.auth.repository.EmailChangeRequestRepository;
import com.example.financas.auth.service.AccountSecurityService;
import com.example.financas.auth.service.AuthService;
import com.example.financas.auth.service.PasswordRecoveryService;
import com.example.financas.auth.service.RefreshTokenService;
import com.example.financas.auth.service.TwoFactorCodeService;
import com.example.financas.config.db.SystemContext;
import com.example.financas.shared.exception.ForbiddenException;
import com.example.financas.shared.exception.NotFoundException;
import com.example.financas.shared.lifecycle.UserDeletionListener;
import com.example.financas.user.domain.entity.User;
import com.example.financas.user.domain.enums.RoleUser;
import com.example.financas.user.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Pedido de exclusao de conta (#67): soft delete com carencia. Na mesma transacao marca {@code deleted_at}/{@code purge_after},
 * revoga sessoes, invalida codigos/tokens pendentes e solta a foto; depois do commit remove a foto no MinIO e avisa os
 * {@link UserDeletionListener} (falha de um nao desfaz a exclusao). O login durante a carencia reativa a conta
 * ({@code AuthService}); passada a carencia, o job de anonimizacao apaga os dados (irreversivel).
 * Roda em contexto de sistema porque o ADMIN apaga conta de outro usuario e o RLS esconde sessoes alheias; a autorizacao
 * (dono ou ADMIN) e conferida antes, e o ADMIN nunca toca em dados financeiros (so o estado da conta).
 */
@Service
public class AccountDeletionService {

    private static final Logger log = LoggerFactory.getLogger(AccountDeletionService.class);

    static final String REASON = "account:deletion-request";

    private final UserRepository userRepository;
    private final AuthService authService;
    private final AccountSecurityService accountSecurityService;
    private final RefreshTokenService refreshTokenService;
    private final TwoFactorCodeService twoFactorCodeService;
    private final PasswordRecoveryService passwordRecoveryService;
    private final EmailChangeRequestRepository emailChangeRequestRepository;
    private final SavePhotoService savePhotoService;
    private final ObjectProvider<UserDeletionListener> listeners;
    private final Clock clock;
    private final TransactionTemplate tx;
    private final long graceDays;

    public AccountDeletionService(UserRepository userRepository, AuthService authService,
                                  AccountSecurityService accountSecurityService, RefreshTokenService refreshTokenService,
                                  TwoFactorCodeService twoFactorCodeService, PasswordRecoveryService passwordRecoveryService,
                                  EmailChangeRequestRepository emailChangeRequestRepository, SavePhotoService savePhotoService,
                                  ObjectProvider<UserDeletionListener> listeners, Clock clock,
                                  PlatformTransactionManager transactionManager,
                                  @Value("${account.deletion.grace-days:30}") long graceDays) {
        this.userRepository = userRepository;
        this.authService = authService;
        this.accountSecurityService = accountSecurityService;
        this.refreshTokenService = refreshTokenService;
        this.twoFactorCodeService = twoFactorCodeService;
        this.passwordRecoveryService = passwordRecoveryService;
        this.emailChangeRequestRepository = emailChangeRequestRepository;
        this.savePhotoService = savePhotoService;
        this.listeners = listeners;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
        this.graceDays = graceDays;
    }

    /**
     * @param id              conta a excluir
     * @param actor           usuario autenticado (dono ou ADMIN)
     * @param currentPassword senha atual; exigida quando o proprio dono pede (ADMIN excluindo outra conta nao informa)
     */
    public void requestDeletion(UUID id, User actor, String currentPassword) {
        this.authService.validateUser(id, actor);
        boolean self = actor.getId().equals(id);
        if (self) {
            this.accountSecurityService.checkCurrentPassword(actor, currentPassword);
        }

        Supplier<Object> markDeleted = () -> this.tx.execute(status -> {
            User user = this.userRepository.findById(id)
                    .filter(u -> u.getDeletedAt() == null)
                    .orElseThrow(() -> new NotFoundException("User not found"));
            if (!self && user.getRole() == RoleUser.ADMIN) {
                throw new ForbiddenException("Acess denied");
            }
            Instant now = Instant.now(this.clock);
            user.setDeletedAt(now);
            user.setPurgeAfter(now.plus(Duration.ofDays(this.graceDays)));
            user.setPhotoUrl(null);
            this.userRepository.save(user);

            this.refreshTokenService.revokeAll(user);
            this.twoFactorCodeService.invalidateCodes(user);
            this.passwordRecoveryService.invalidAllTokens(user);
            List<EmailChangeRequest> pending = this.emailChangeRequestRepository.findByUserAndValidTrue(user);
            pending.forEach(r -> r.setValid(false));
            this.emailChangeRequestRepository.saveAll(pending);
            return null;
        });
        SystemContext.run(REASON, markDeleted);

        // Depois do commit e fora de transacao: integracoes externas nao seguram conexao do banco nem desfazem a exclusao.
        try {
            this.savePhotoService.deletePhotos(id);
        } catch (RuntimeException e) {
            log.error("Falha ao remover a foto do usuario {} na exclusao (a purga tenta de novo)", id, e);
        }
        for (UserDeletionListener listener : this.listeners.orderedStream().toList()) {
            try {
                listener.onDeletionRequested(id);
            } catch (RuntimeException e) {
                log.error("Falha em {} ao tratar a exclusao do usuario {}", listener.getClass().getSimpleName(), id, e);
            }
        }
        log.info("Exclusao de conta solicitada para o usuario {}", id);
    }
}
