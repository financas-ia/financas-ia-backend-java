package com.example.financas.user.service;

import com.example.financas.auth.repository.EmailChangeRequestRepository;
import com.example.financas.auth.service.PasswordRecoveryService;
import com.example.financas.auth.service.RefreshTokenService;
import com.example.financas.auth.service.TwoFactorCodeService;
import com.example.financas.config.db.DbContext;
import com.example.financas.shared.exception.ForbiddenException;
import com.example.financas.shared.exception.NotFoundException;
import com.example.financas.user.domain.entity.User;
import com.example.financas.user.domain.enums.RoleUser;
import com.example.financas.user.domain.enums.UserStatus;
import com.example.financas.user.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class UserStatusServiceTest {

    @Mock
    private UserRepository userRepository;
    @Mock
    private RefreshTokenService refreshTokenService;
    @Mock
    private TwoFactorCodeService twoFactorCodeService;
    @Mock
    private PasswordRecoveryService passwordRecoveryService;
    @Mock
    private EmailChangeRequestRepository emailChangeRequestRepository;
    @Mock
    private PlatformTransactionManager transactionManager;

    @InjectMocks
    private UserStatusService service;

    private static User user(RoleUser role) {
        User u = new User();
        u.setId(UUID.randomUUID());
        u.setRole(role);
        u.setEmail("u@x.com");
        u.setName("U");
        u.setPhoneNumber("11999999999");
        u.setDateOfBirth(LocalDate.of(1990, 1, 1));
        return u;
    }

    @Test
    void updateStatus_block_savesAndRevokesInSystemContext() {
        User target = user(RoleUser.USER);
        when(userRepository.findById(target.getId())).thenReturn(Optional.of(target));
        AtomicReference<DbContext.Resolved> seen = new AtomicReference<>();
        doAnswer(inv -> {
            seen.set(DbContext.resolve().orElse(null));
            return null;
        }).when(refreshTokenService).revokeAll(target);

        var response = service.updateStatus(target.getId(), UserStatus.BLOCKED, user(RoleUser.ADMIN));

        assertEquals("BLOCKED", response.status());
        assertTrue(target.isBlocked());
        assertTrue(seen.get().system());
        verify(userRepository).save(target);
        verify(twoFactorCodeService).invalidateCodes(target);
        verify(passwordRecoveryService).invalidAllTokens(target);
        verify(emailChangeRequestRepository).findByUserAndValidTrue(target);
    }

    @Test
    void updateStatus_activate_restoresActive() {
        User target = user(RoleUser.USER);
        target.setStatus(UserStatus.BLOCKED);
        when(userRepository.findById(target.getId())).thenReturn(Optional.of(target));

        var response = service.updateStatus(target.getId(), UserStatus.ACTIVE, user(RoleUser.ADMIN));

        assertEquals("ACTIVE", response.status());
        assertFalse(target.isBlocked());
    }

    @Test
    void updateStatus_self_isForbidden() {
        User admin = user(RoleUser.ADMIN);

        assertThrows(ForbiddenException.class, () -> service.updateStatus(admin.getId(), UserStatus.BLOCKED, admin));

        verifyNoInteractions(userRepository, refreshTokenService);
    }

    @Test
    void updateStatus_nonAdminActor_isForbidden() {
        assertThrows(ForbiddenException.class,
                () -> service.updateStatus(UUID.randomUUID(), UserStatus.BLOCKED, user(RoleUser.USER)));

        verifyNoInteractions(userRepository);
    }

    @Test
    void updateStatus_adminTarget_isForbidden() {
        User target = user(RoleUser.ADMIN);
        when(userRepository.findById(target.getId())).thenReturn(Optional.of(target));

        assertThrows(ForbiddenException.class,
                () -> service.updateStatus(target.getId(), UserStatus.BLOCKED, user(RoleUser.ADMIN)));

        verify(userRepository, never()).save(any());
        verifyNoInteractions(refreshTokenService);
    }

    @Test
    void updateStatus_unknownOrDeletedUser_throwsNotFound() {
        User deleted = user(RoleUser.USER);
        deleted.setDeletedAt(Instant.parse("2026-12-10T00:00:00Z"));
        when(userRepository.findById(deleted.getId())).thenReturn(Optional.of(deleted));
        UUID unknown = UUID.randomUUID();
        when(userRepository.findById(unknown)).thenReturn(Optional.empty());
        User admin = user(RoleUser.ADMIN);

        assertThrows(NotFoundException.class, () -> service.updateStatus(deleted.getId(), UserStatus.BLOCKED, admin));
        assertThrows(NotFoundException.class, () -> service.updateStatus(unknown, UserStatus.BLOCKED, admin));
    }
}
