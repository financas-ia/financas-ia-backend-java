package com.example.financas.user.service;

import com.example.financas.auth.domain.entity.EmailChangeRequest;
import com.example.financas.auth.repository.EmailChangeRequestRepository;
import com.example.financas.auth.service.PasswordRecoveryService;
import com.example.financas.auth.service.RefreshTokenService;
import com.example.financas.auth.service.TwoFactorCodeService;
import com.example.financas.config.db.SystemContext;
import com.example.financas.shared.exception.ForbiddenException;
import com.example.financas.shared.exception.NotFoundException;
import com.example.financas.user.domain.dto.UserResponseDTO;
import com.example.financas.user.domain.entity.User;
import com.example.financas.user.domain.enums.RoleUser;
import com.example.financas.user.domain.enums.UserStatus;
import com.example.financas.user.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Bloqueio/ativacao de usuario pelo ADMIN (#134). Na mesma transacao grava o status, revoga sessoes e invalida
 * codigos/tokens pendentes. Roda em contexto de sistema porque o RLS esconde as sessoes de outro usuario; a
 * autorizacao e conferida aqui. Nunca toca em dados financeiros.
 */
@Service
public class UserStatusService {

    private static final Logger log = LoggerFactory.getLogger(UserStatusService.class);

    static final String REASON = "account:status-change";

    private final UserRepository userRepository;
    private final RefreshTokenService refreshTokenService;
    private final TwoFactorCodeService twoFactorCodeService;
    private final PasswordRecoveryService passwordRecoveryService;
    private final EmailChangeRequestRepository emailChangeRequestRepository;
    private final TransactionTemplate tx;

    public UserStatusService(UserRepository userRepository, RefreshTokenService refreshTokenService,
                             TwoFactorCodeService twoFactorCodeService, PasswordRecoveryService passwordRecoveryService,
                             EmailChangeRequestRepository emailChangeRequestRepository,
                             PlatformTransactionManager transactionManager) {
        this.userRepository = userRepository;
        this.refreshTokenService = refreshTokenService;
        this.twoFactorCodeService = twoFactorCodeService;
        this.passwordRecoveryService = passwordRecoveryService;
        this.emailChangeRequestRepository = emailChangeRequestRepository;
        this.tx = new TransactionTemplate(transactionManager);
    }

    public UserResponseDTO updateStatus(UUID id, UserStatus status, User actor) {
        if (actor.getRole() != RoleUser.ADMIN || actor.getId().equals(id)) {
            throw new ForbiddenException("Acess denied");
        }

        Supplier<UserResponseDTO> change = () -> this.tx.execute(t -> {
            User user = this.userRepository.findById(id)
                    .filter(u -> u.getDeletedAt() == null)
                    .orElseThrow(() -> new NotFoundException("User not found"));
            if (user.getRole() == RoleUser.ADMIN) {
                throw new ForbiddenException("Acess denied");
            }
            user.setStatus(status);
            this.userRepository.save(user);

            // Tambem na reativacao: derruba sessao criada por um login concorrente com o bloqueio.
            this.refreshTokenService.revokeAll(user);
            this.twoFactorCodeService.invalidateCodes(user);
            this.passwordRecoveryService.invalidAllTokens(user);
            List<EmailChangeRequest> pending = this.emailChangeRequestRepository.findByUserAndValidTrue(user);
            pending.forEach(r -> r.setValid(false));
            this.emailChangeRequestRepository.saveAll(pending);
            return new UserResponseDTO(user);
        });
        UserResponseDTO response = SystemContext.run(REASON, change);

        log.info("Status do usuario {} alterado para {} pelo admin {}", id, status, actor.getId());
        return response;
    }
}
