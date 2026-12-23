package com.example.financas.auth.service;

import com.example.financas.auth.repository.EmailChangeRequestRepository;
import com.example.financas.auth.repository.EmailVerificationTokenRepository;
import com.example.financas.auth.repository.PasswordRecoveryRepository;
import com.example.financas.auth.repository.RefreshTokenRepository;
import com.example.financas.auth.repository.TwoFactorCodeRepository;
import com.example.financas.shared.lifecycle.UserDataEraser;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Purga da conta (trilha B): apaga sessoes, codigos 2FA, tokens de recuperacao de senha e pedidos de troca de e-mail e tokens de verificacao
 * (este guarda o novo e-mail, PII). Roda dentro da transacao do job de anonimizacao, em contexto de sistema.
 */
@Component
public class UserAuthDataEraser implements UserDataEraser {

    private final RefreshTokenRepository refreshTokenRepository;
    private final TwoFactorCodeRepository twoFactorCodeRepository;
    private final PasswordRecoveryRepository passwordRecoveryRepository;
    private final EmailChangeRequestRepository emailChangeRequestRepository;
    private final EmailVerificationTokenRepository emailVerificationTokenRepository;

    public UserAuthDataEraser(RefreshTokenRepository refreshTokenRepository, TwoFactorCodeRepository twoFactorCodeRepository,
                              PasswordRecoveryRepository passwordRecoveryRepository,
                              EmailChangeRequestRepository emailChangeRequestRepository,
                              EmailVerificationTokenRepository emailVerificationTokenRepository) {
        this.refreshTokenRepository = refreshTokenRepository;
        this.twoFactorCodeRepository = twoFactorCodeRepository;
        this.passwordRecoveryRepository = passwordRecoveryRepository;
        this.emailChangeRequestRepository = emailChangeRequestRepository;
        this.emailVerificationTokenRepository = emailVerificationTokenRepository;
    }

    @Override
    public void erase(UUID userId) {
        this.refreshTokenRepository.deleteAllByUserId(userId);
        this.twoFactorCodeRepository.deleteAllByUserId(userId);
        this.passwordRecoveryRepository.deleteAllByUserId(userId);
        this.emailChangeRequestRepository.deleteAllByUserId(userId);
        this.emailVerificationTokenRepository.deleteAllByUserId(userId);
    }
}
