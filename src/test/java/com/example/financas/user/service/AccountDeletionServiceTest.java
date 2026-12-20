package com.example.financas.user.service;

import com.example.financas.auth.repository.EmailChangeRequestRepository;
import com.example.financas.auth.service.AccountSecurityService;
import com.example.financas.auth.service.AuthService;
import com.example.financas.auth.service.PasswordRecoveryService;
import com.example.financas.auth.service.RefreshTokenService;
import com.example.financas.auth.service.TwoFactorCodeService;
import com.example.financas.config.db.DbContext;
import com.example.financas.shared.exception.ExternalServiceException;
import com.example.financas.shared.exception.ForbiddenException;
import com.example.financas.shared.exception.NotFoundException;
import com.example.financas.shared.exception.dto.BadRequestException;
import com.example.financas.shared.lifecycle.UserDeletionListener;
import com.example.financas.user.domain.entity.User;
import com.example.financas.user.domain.enums.RoleUser;
import com.example.financas.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AccountDeletionServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-20T12:00:00Z");

    @Mock private UserRepository userRepository;
    @Mock private AuthService authService;
    @Mock private AccountSecurityService accountSecurityService;
    @Mock private RefreshTokenService refreshTokenService;
    @Mock private TwoFactorCodeService twoFactorCodeService;
    @Mock private PasswordRecoveryService passwordRecoveryService;
    @Mock private EmailChangeRequestRepository emailChangeRequestRepository;
    @Mock private SavePhotoService savePhotoService;
    @Mock private PlatformTransactionManager txManager;

    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    private User owner;
    private User admin;

    @BeforeEach
    void setUp() {
        lenient().when(txManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        owner = user(RoleUser.USER);
        admin = user(RoleUser.ADMIN);
    }

    private static User user(RoleUser role) {
        User u = new User();
        u.setId(UUID.randomUUID());
        u.setEmail(u.getId() + "@x.com");
        u.setRole(role);
        u.setPhotoUrl("http://x/photo.png");
        return u;
    }

    private AccountDeletionService service(UserDeletionListener... listeners) {
        DefaultListableBeanFactory factory = new DefaultListableBeanFactory();
        for (int i = 0; i < listeners.length; i++) {
            factory.registerSingleton("listener" + i, listeners[i]);
        }
        ObjectProvider<UserDeletionListener> provider = factory.getBeanProvider(UserDeletionListener.class);
        return new AccountDeletionService(userRepository, authService, accountSecurityService, refreshTokenService,
                twoFactorCodeService, passwordRecoveryService, emailChangeRequestRepository, savePhotoService,
                provider, clock, txManager, 30);
    }

    @Test
    void requestDeletion_owner_marksDeletedRevokesSessionsAndRemovesPhoto() {
        when(userRepository.findById(owner.getId())).thenReturn(Optional.of(owner));
        AtomicReference<DbContext.Resolved> ctx = new AtomicReference<>();
        doAnswer(inv -> {
            ctx.set(DbContext.resolve().orElse(null));
            return 1;
        }).when(refreshTokenService).revokeAll(owner);
        UserDeletionListener listener = mock(UserDeletionListener.class);

        service(listener).requestDeletion(owner.getId(), owner, "Senha1234");

        verify(accountSecurityService).checkCurrentPassword(owner, "Senha1234");
        assertEquals(NOW, owner.getDeletedAt());
        assertEquals(NOW.plus(java.time.Duration.ofDays(30)), owner.getPurgeAfter());
        assertNull(owner.getPhotoUrl());
        verify(userRepository).save(owner);
        verify(twoFactorCodeService).invalidateCodes(owner);
        verify(passwordRecoveryService).invalidAllTokens(owner);
        verify(emailChangeRequestRepository).findByUserAndValidTrue(owner);
        verify(savePhotoService).deletePhotos(owner.getId());
        verify(listener).onDeletionRequested(owner.getId());
        assertTrue(ctx.get().system());
        assertEquals("account:deletion-request", ctx.get().reason());
    }

    @Test
    void requestDeletion_wrongPassword_hasNoEffects() {
        doThrow(new BadRequestException("Current password is incorrect")).when(accountSecurityService).checkCurrentPassword(owner, "x");

        assertThrows(BadRequestException.class, () -> service().requestDeletion(owner.getId(), owner, "x"));

        verifyNoInteractions(userRepository, refreshTokenService, savePhotoService);
        assertNull(owner.getDeletedAt());
    }

    @Test
    void requestDeletion_otherUserNotAdmin_isForbidden() {
        doThrow(new ForbiddenException("Acess denied")).when(authService).validateUser(admin.getId(), owner);

        assertThrows(ForbiddenException.class, () -> service().requestDeletion(admin.getId(), owner, null));

        verifyNoInteractions(userRepository, accountSecurityService);
    }

    @Test
    void requestDeletion_adminDeletesRegularUser_noPasswordNeeded() {
        when(userRepository.findById(owner.getId())).thenReturn(Optional.of(owner));

        service().requestDeletion(owner.getId(), admin, null);

        verify(accountSecurityService, never()).checkCurrentPassword(any(), any());
        assertEquals(NOW, owner.getDeletedAt());
    }

    @Test
    void requestDeletion_adminDeletesAnotherAdmin_isForbidden() {
        User other = user(RoleUser.ADMIN);
        when(userRepository.findById(other.getId())).thenReturn(Optional.of(other));

        assertThrows(ForbiddenException.class, () -> service().requestDeletion(other.getId(), admin, null));

        assertNull(other.getDeletedAt());
        verifyNoInteractions(refreshTokenService, savePhotoService);
    }

    @Test
    void requestDeletion_unknownOrAlreadyDeleted_isNotFound() {
        owner.setDeletedAt(NOW.minusSeconds(60));
        when(userRepository.findById(owner.getId())).thenReturn(Optional.of(owner));
        UUID missing = UUID.randomUUID();
        when(userRepository.findById(missing)).thenReturn(Optional.empty());

        assertThrows(NotFoundException.class, () -> service().requestDeletion(owner.getId(), admin, null));
        assertThrows(NotFoundException.class, () -> service().requestDeletion(missing, admin, null));

        verify(refreshTokenService, never()).revokeAll(any());
    }

    @Test
    void requestDeletion_listenerAndPhotoFailures_doNotUndoDeletion() {
        when(userRepository.findById(owner.getId())).thenReturn(Optional.of(owner));
        doThrow(new ExternalServiceException("minio")).when(savePhotoService).deletePhotos(owner.getId());
        UserDeletionListener failing = mock(UserDeletionListener.class);
        doThrow(new IllegalStateException("pluggy")).when(failing).onDeletionRequested(owner.getId());
        UserDeletionListener other = mock(UserDeletionListener.class);

        assertDoesNotThrow(() -> service(failing, other).requestDeletion(owner.getId(), owner, "Senha1234"));

        assertEquals(NOW, owner.getDeletedAt());
        verify(other).onDeletionRequested(owner.getId());
    }

    @Test
    void requestDeletion_withoutAnyListenerRegistered_works() {
        when(userRepository.findById(owner.getId())).thenReturn(Optional.of(owner));

        assertDoesNotThrow(() -> service().requestDeletion(owner.getId(), owner, "Senha1234"));
        assertEquals(NOW, owner.getDeletedAt());
    }
}
