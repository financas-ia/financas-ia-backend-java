package com.example.financas.user.service;

import com.example.financas.shared.lifecycle.UserDataEraser;
import com.example.financas.user.domain.entity.User;
import com.example.financas.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AccountAnonymizationServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-20T12:00:00Z");

    @Mock private UserRepository userRepository;
    @Mock private PasswordEncoder passwordEncoder;
    @Mock private SavePhotoService savePhotoService;
    @Mock private PlatformTransactionManager txManager;

    @BeforeEach
    void setUp() {
        lenient().when(txManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
    }

    private AccountAnonymizationService service(int batch, UserDataEraser... erasers) {
        DefaultListableBeanFactory factory = new DefaultListableBeanFactory();
        for (int i = 0; i < erasers.length; i++) {
            factory.registerSingleton("eraser" + i, erasers[i]);
        }
        ObjectProvider<UserDataEraser> provider = factory.getBeanProvider(UserDataEraser.class);
        return new AccountAnonymizationService(userRepository, provider, passwordEncoder, savePhotoService, Clock.fixed(NOW, ZoneOffset.UTC), txManager, batch);
    }

    private static User due() {
        User u = new User();
        u.setId(UUID.randomUUID());
        u.setEmail("joao@x.com");
        u.setCpf("52998224725");
        u.setName("Joao");
        u.setPhoneNumber("11999999999");
        u.setPhotoUrl("http://x/p.png");
        u.setTwoFactorEnabled(true);
        u.setLastLoginAt(NOW.minusSeconds(3600L * 24 * 40));
        u.setDeletedAt(NOW.minusSeconds(3600L * 24 * 31));
        u.setPurgeAfter(NOW.minusSeconds(3600));
        return u;
    }

    @Test
    void anonymizeDue_expiredAccount_runsErasersAndAnonymizesPii() {
        User u = due();
        UserDataEraser eraser = mock(UserDataEraser.class);
        when(userRepository.findPurgeableIds(eq(NOW), any(), any())).thenReturn(List.of(u.getId()));
        when(userRepository.findById(u.getId())).thenReturn(Optional.of(u));
        when(passwordEncoder.encode(any())).thenReturn("hash");

        int done = service(100, eraser).anonymizeDue();

        assertEquals(1, done);
        verify(eraser).erase(u.getId());
        assertEquals("anonymized-" + u.getId() + "@anonymized.invalid", u.getEmail());
        assertNull(u.getCpf());
        assertEquals("Usuario anonimizado", u.getName());
        assertEquals("", u.getPhoneNumber());
        assertNull(u.getPhotoUrl());
        assertFalse(u.isTwoFactorEnabled());
        assertNull(u.getLastLoginAt());
        assertEquals("hash", u.getPassword());
        assertEquals(NOW, u.getAnonymizedAt());
        verify(userRepository).save(u);
        verify(savePhotoService).deletePhotos(u.getId());
    }

    @Test
    void anonymizeDue_photoRemovalFails_stillCountsAndDoesNotThrow() {
        User u = due();
        when(userRepository.findPurgeableIds(eq(NOW), any(), any())).thenReturn(List.of(u.getId()));
        when(userRepository.findById(u.getId())).thenReturn(Optional.of(u));
        when(passwordEncoder.encode(any())).thenReturn("hash");
        doThrow(new com.example.financas.shared.exception.ExternalServiceException("minio")).when(savePhotoService).deletePhotos(u.getId());

        assertEquals(1, service(100).anonymizeDue());
        assertNotNull(u.getAnonymizedAt());
    }

    @Test
    void anonymizeDue_withoutErasers_stillAnonymizes() {
        User u = due();
        when(userRepository.findPurgeableIds(eq(NOW), any(), any())).thenReturn(List.of(u.getId()));
        when(userRepository.findById(u.getId())).thenReturn(Optional.of(u));
        when(passwordEncoder.encode(any())).thenReturn("hash");

        assertEquals(1, service(100).anonymizeDue());
        assertNotNull(u.getAnonymizedAt());
    }

    @Test
    void anonymizeDue_noCandidates_changesNothing() {
        when(userRepository.findPurgeableIds(eq(NOW), any(), any())).thenReturn(List.of());

        assertEquals(0, service(100).anonymizeDue());

        verify(userRepository, never()).save(any());
    }

    @Test
    void anonymizeDue_alreadyAnonymizedOrNotDueAnymore_isSkipped() {
        User done = due();
        done.setAnonymizedAt(NOW.minusSeconds(10));
        User notDue = due();
        notDue.setPurgeAfter(NOW.plusSeconds(60));
        when(userRepository.findPurgeableIds(eq(NOW), any(), any())).thenReturn(List.of(done.getId(), notDue.getId()));
        when(userRepository.findById(done.getId())).thenReturn(Optional.of(done));
        when(userRepository.findById(notDue.getId())).thenReturn(Optional.of(notDue));
        UserDataEraser eraser = mock(UserDataEraser.class);

        assertEquals(0, service(100, eraser).anonymizeDue());

        verifyNoInteractions(eraser);
        verify(userRepository, never()).save(any());
    }

    @Test
    void anonymizeDue_errorInOneUser_otherUsersContinue() {
        User bad = due();
        User good = due();
        UserDataEraser eraser = mock(UserDataEraser.class);
        doThrow(new IllegalStateException("fk joao@x.com")).when(eraser).erase(bad.getId());
        when(userRepository.findPurgeableIds(eq(NOW), any(), any())).thenReturn(List.of(bad.getId(), good.getId()));
        when(userRepository.findById(bad.getId())).thenReturn(Optional.of(bad));
        when(userRepository.findById(good.getId())).thenReturn(Optional.of(good));
        when(passwordEncoder.encode(any())).thenReturn("hash");

        assertEquals(1, service(100, eraser).anonymizeDue());

        assertNull(bad.getAnonymizedAt());
        assertEquals(NOW, good.getAnonymizedAt());
    }

    @Test
    void anonymizeDue_fullBatch_fetchesNextPageAfterLastId() {
        User a = due();
        User b = due();
        when(userRepository.findPurgeableIds(eq(NOW), eq(null), any())).thenReturn(List.of(a.getId()));
        when(userRepository.findPurgeableIds(eq(NOW), eq(a.getId()), any())).thenReturn(List.of(b.getId()));
        when(userRepository.findPurgeableIds(eq(NOW), eq(b.getId()), any())).thenReturn(List.of());
        when(userRepository.findById(a.getId())).thenReturn(Optional.of(a));
        when(userRepository.findById(b.getId())).thenReturn(Optional.of(b));
        when(passwordEncoder.encode(any())).thenReturn("hash");

        assertEquals(2, service(1).anonymizeDue());
    }
}
