package com.example.financas.auth.service;

import com.example.financas.auth.domain.entity.RefreshToken;
import com.example.financas.auth.repository.RefreshTokenRepository;
import com.example.financas.config.jwt.RefreshTokenJwt;
import com.example.financas.shared.exception.dto.BadRequestException;
import com.example.financas.user.domain.entity.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class RefreshTokenServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-01T12:00:00Z");

    @Mock
    private RefreshTokenJwt jwt;
    @Mock
    private RefreshTokenRepository repository;

    private RefreshTokenService service;
    private User user;

    @BeforeEach
    void setup() {
        MockitoAnnotations.openMocks(this);
        service = new RefreshTokenService(jwt, repository, Clock.fixed(NOW, ZoneOffset.UTC));
        user = new User();
        user.setId(UUID.randomUUID());
        user.setEmail("a@x.com");
    }

    private RefreshToken row(UUID family, Instant expiresAt, Instant revokedAt) {
        RefreshToken r = new RefreshToken();
        r.setId(UUID.randomUUID());
        r.setFamilyId(family);
        r.setUser(user);
        r.setExpiresAt(expiresAt);
        r.setRevokedAt(revokedAt);
        return r;
    }

    @Test
    void startSession_storesOnlyHashOfTheToken() {
        when(jwt.generateToken(eq("a@x.com"), any(UUID.class))).thenReturn("jwt-token");
        when(jwt.expiresAt("jwt-token")).thenReturn(NOW.plusSeconds(600));

        String token = service.startSession(user, "UA");

        assertEquals("jwt-token", token);
        ArgumentCaptor<RefreshToken> saved = ArgumentCaptor.forClass(RefreshToken.class);
        verify(repository).save(saved.capture());
        assertEquals(RefreshTokenService.hash("jwt-token"), saved.getValue().getTokenHash());
        assertEquals(64, saved.getValue().getTokenHash().length());
        assertNotEquals("jwt-token", saved.getValue().getTokenHash());
        assertEquals("UA", saved.getValue().getUserAgent());
        assertEquals(NOW.plusSeconds(600), saved.getValue().getExpiresAt());
        assertNotNull(saved.getValue().getFamilyId());
    }

    @Test
    void startSession_longUserAgent_isTruncatedTo255() {
        when(jwt.generateToken(eq("a@x.com"), any(UUID.class))).thenReturn("t");
        when(jwt.expiresAt("t")).thenReturn(NOW.plusSeconds(60));

        service.startSession(user, "x".repeat(400));

        ArgumentCaptor<RefreshToken> saved = ArgumentCaptor.forClass(RefreshToken.class);
        verify(repository).save(saved.capture());
        assertEquals(255, saved.getValue().getUserAgent().length());
    }

    @Test
    void startSession_withSixActiveSessions_revokesOldestFamilyOnly() {
        when(jwt.generateToken(eq("a@x.com"), any(UUID.class))).thenReturn("t");
        when(jwt.expiresAt("t")).thenReturn(NOW.plusSeconds(60));
        List<RefreshToken> active = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            active.add(row(UUID.randomUUID(), NOW.plusSeconds(60), null));
        }
        when(repository.findByUserAndRevokedAtIsNullAndExpiresAtAfterOrderByCreatedAtAsc(user, NOW)).thenReturn(active);

        service.startSession(user, null);

        verify(repository).revokeFamily(active.get(0).getFamilyId(), NOW);
        verify(repository, times(1)).revokeFamily(any(), any());
    }

    @Test
    void startSession_withFiveActiveSessions_revokesNothing() {
        when(jwt.generateToken(eq("a@x.com"), any(UUID.class))).thenReturn("t");
        when(jwt.expiresAt("t")).thenReturn(NOW.plusSeconds(60));
        List<RefreshToken> active = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            active.add(row(UUID.randomUUID(), NOW.plusSeconds(60), null));
        }
        when(repository.findByUserAndRevokedAtIsNullAndExpiresAtAfterOrderByCreatedAtAsc(user, NOW)).thenReturn(active);

        service.startSession(user, null);

        verify(repository, never()).revokeFamily(any(), any());
    }

    @Test
    void rotate_validToken_consumesAndIssuesNewTokenInSameFamily() {
        UUID family = UUID.randomUUID();
        RefreshToken current = row(family, NOW.plusSeconds(60), null);
        when(jwt.validateToken("old")).thenReturn("a@x.com");
        when(repository.findByTokenHash(RefreshTokenService.hash("old"))).thenReturn(Optional.of(current));
        when(repository.consume(current.getId(), NOW)).thenReturn(1);
        when(jwt.generateToken("a@x.com", family)).thenReturn("new");
        when(jwt.expiresAt("new")).thenReturn(NOW.plusSeconds(120));

        RefreshTokenService.Rotation rotation = service.rotate("old", "UA");

        assertEquals("new", rotation.refreshToken());
        assertSame(user, rotation.user());
        ArgumentCaptor<RefreshToken> saved = ArgumentCaptor.forClass(RefreshToken.class);
        verify(repository).save(saved.capture());
        assertEquals(family, saved.getValue().getFamilyId());
        verify(repository, never()).revokeFamily(any(), any());
    }

    @Test
    void rotate_alreadyRevokedToken_revokesFamilyAndReturnsNull() {
        UUID family = UUID.randomUUID();
        RefreshToken used = row(family, NOW.plusSeconds(60), NOW.minusSeconds(5));
        when(jwt.validateToken("used")).thenReturn("a@x.com");
        when(repository.findByTokenHash(RefreshTokenService.hash("used"))).thenReturn(Optional.of(used));

        assertNull(service.rotate("used", null));

        verify(repository).revokeFamily(family, NOW);
        verify(repository, never()).save(any());
    }

    @Test
    void rotate_concurrentConsumeLost_treatedAsReuse() {
        UUID family = UUID.randomUUID();
        RefreshToken current = row(family, NOW.plusSeconds(60), null);
        when(jwt.validateToken("t")).thenReturn("a@x.com");
        when(repository.findByTokenHash(RefreshTokenService.hash("t"))).thenReturn(Optional.of(current));
        when(repository.consume(current.getId(), NOW)).thenReturn(0);

        assertNull(service.rotate("t", null));

        verify(repository).revokeFamily(family, NOW);
        verify(repository, never()).save(any());
    }

    @Test
    void rotate_invalidJwt_throwsBadRequestWithoutTouchingDatabase() {
        when(jwt.validateToken("bad")).thenReturn(null);

        assertThrows(BadRequestException.class, () -> service.rotate("bad", null));

        verifyNoInteractions(repository);
    }

    @Test
    void rotate_unknownToken_throwsBadRequest() {
        when(jwt.validateToken("t")).thenReturn("a@x.com");
        when(repository.findByTokenHash(any())).thenReturn(Optional.empty());

        assertThrows(BadRequestException.class, () -> service.rotate("t", null));

        verify(repository, never()).revokeFamily(any(), any());
    }

    @Test
    void rotate_expiredInDatabase_throwsBadRequestWithoutRevoking() {
        RefreshToken expired = row(UUID.randomUUID(), NOW.minusSeconds(1), null);
        when(jwt.validateToken("t")).thenReturn("a@x.com");
        when(repository.findByTokenHash(any())).thenReturn(Optional.of(expired));

        assertThrows(BadRequestException.class, () -> service.rotate("t", null));

        verify(repository, never()).consume(any(), any());
        verify(repository, never()).revokeFamily(any(), any());
    }

    @Test
    void revokeSession_ownToken_revokesFamily() {
        UUID family = UUID.randomUUID();
        when(repository.findByTokenHashAndUser_Id(RefreshTokenService.hash("t"), user.getId()))
                .thenReturn(Optional.of(row(family, NOW.plusSeconds(60), null)));

        service.revokeSession("t", user);

        verify(repository).revokeFamily(family, NOW);
    }

    @Test
    void revokeSession_tokenOfAnotherUser_throwsBadRequestAndRevokesNothing() {
        when(repository.findByTokenHashAndUser_Id(any(), eq(user.getId()))).thenReturn(Optional.empty());

        assertThrows(BadRequestException.class, () -> service.revokeSession("foreign", user));

        verify(repository, never()).revokeFamily(any(), any());
    }

    @Test
    void revokeAll_revokesEveryActiveTokenOfTheUser() {
        service.revokeAll(user);

        verify(repository).revokeAllByUser(user.getId(), NOW);
    }

    @Test
    void revokeOthers_withCurrentToken_keepsItsFamily() {
        UUID family = UUID.randomUUID();
        RefreshToken current = new RefreshToken();
        current.setFamilyId(family);
        current.setExpiresAt(NOW.plusSeconds(60));
        when(repository.findByTokenHashAndUser_Id(RefreshTokenService.hash("cur"), user.getId())).thenReturn(Optional.of(current));

        service.revokeOthers(user, "cur");

        verify(repository).revokeAllByUserExceptFamily(user.getId(), family, NOW);
        verify(repository, never()).revokeAllByUser(any(), any());
    }

    @Test
    void revokeOthers_withoutOrUnknownToken_revokesAll() {
        when(repository.findByTokenHashAndUser_Id(any(), any())).thenReturn(Optional.empty());

        service.revokeOthers(user, null);
        service.revokeOthers(user, "unknown");

        verify(repository, times(2)).revokeAllByUser(user.getId(), NOW);
        verify(repository, never()).revokeAllByUserExceptFamily(any(), any(), any());
    }

    @Test
    void deleteStale_usesSevenDayAndThirtyDayCutoffs() {
        when(repository.deleteStale(NOW.minusSeconds(7 * 86400L), NOW.minusSeconds(30 * 86400L))).thenReturn(3);

        assertEquals(3, service.deleteStale());
    }

    @Test
    void rotate_blockedUser_throwsBadRequestWithoutIssuingToken() {
        user.setStatus(com.example.financas.user.domain.enums.UserStatus.BLOCKED);
        RefreshToken current = row(UUID.randomUUID(), NOW.plusSeconds(60), null);
        when(jwt.validateToken("old")).thenReturn("a@x.com");
        when(repository.findByTokenHash(RefreshTokenService.hash("old"))).thenReturn(Optional.of(current));

        assertThrows(com.example.financas.shared.exception.dto.BadRequestException.class,
                () -> service.rotate("old", "UA"));

        verify(repository, never()).consume(any(), any());
        verify(repository, never()).save(any());
    }
}
