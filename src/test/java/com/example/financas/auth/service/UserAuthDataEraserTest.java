package com.example.financas.auth.service;

import com.example.financas.auth.repository.EmailChangeRequestRepository;
import com.example.financas.auth.repository.EmailVerificationTokenRepository;
import com.example.financas.auth.repository.PasswordRecoveryRepository;
import com.example.financas.auth.repository.RefreshTokenRepository;
import com.example.financas.auth.repository.TwoFactorCodeRepository;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.mockito.Mockito.*;

class UserAuthDataEraserTest {

    @Test
    void erase_deletesSessionsCodesRecoveriesAndEmailChangeRequests() {
        RefreshTokenRepository tokens = mock(RefreshTokenRepository.class);
        TwoFactorCodeRepository codes = mock(TwoFactorCodeRepository.class);
        PasswordRecoveryRepository recoveries = mock(PasswordRecoveryRepository.class);
        EmailChangeRequestRepository emailChanges = mock(EmailChangeRequestRepository.class);
        EmailVerificationTokenRepository verifications = mock(EmailVerificationTokenRepository.class);
        UUID id = UUID.randomUUID();

        new UserAuthDataEraser(tokens, codes, recoveries, emailChanges, verifications).erase(id);

        verify(tokens).deleteAllByUserId(id);
        verify(codes).deleteAllByUserId(id);
        verify(recoveries).deleteAllByUserId(id);
        verify(emailChanges).deleteAllByUserId(id);
        verify(verifications).deleteAllByUserId(id);
    }
}
