package com.example.financas.auth.service;

import com.example.financas.auth.domain.entity.RefreshToken;
import com.example.financas.auth.repository.RefreshTokenRepository;
import com.example.financas.config.jwt.RefreshTokenJwt;
import com.example.financas.shared.exception.dto.BadRequestException;
import com.example.financas.user.domain.entity.User;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

/**
 * Sessoes por refresh token (ADR-011): guarda so o SHA-256 do JWT, uma familia por login, rotacao a cada
 * refresh e revogacao da familia inteira se um token ja usado for reapresentado.
 * Todos os metodos devem rodar dentro de uma transacao aberta pelo chamador (com RLS, sem ela o banco devolve zero linhas).
 */
@Service
public class RefreshTokenService {

    static final int MAX_ACTIVE_SESSIONS = 5;
    static final Duration EXPIRED_RETENTION = Duration.ofDays(7);
    static final Duration REVOKED_RETENTION = Duration.ofDays(30);
    private static final int USER_AGENT_MAX = 255;

    /** Resultado de uma rotacao: o usuario dono e o novo refresh token (em claro, so para a resposta). */
    public record Rotation(User user, String refreshToken) {
    }

    private final RefreshTokenJwt refreshTokenJwt;
    private final RefreshTokenRepository refreshTokenRepository;
    private final Clock clock;

    public RefreshTokenService(RefreshTokenJwt refreshTokenJwt, RefreshTokenRepository refreshTokenRepository, Clock clock) {
        this.refreshTokenJwt = refreshTokenJwt;
        this.refreshTokenRepository = refreshTokenRepository;
        this.clock = clock;
    }

    /** Abre uma sessao nova (familia nova) e devolve o refresh token. Se passar de 5 sessoes ativas, revoga a mais antiga. */
    public String startSession(User user, String userAgent) {
        String token = store(user, UUID.randomUUID(), userAgent);
        enforceSessionLimit(user);
        return token;
    }

    /**
     * Rotaciona o token: consome o enviado e emite outro na mesma familia.
     * Token invalido, desconhecido ou expirado lanca 400 (sem escrever nada). Token ja revogado (reuso) revoga a familia
     * inteira e devolve {@code null}: o chamador precisa commitar a revogacao e so depois responder 400.
     */
    public Rotation rotate(String token, String userAgent) {
        if (token == null || this.refreshTokenJwt.validateToken(token) == null) {
            throw new BadRequestException("Invalid refresh token");
        }
        Instant now = Instant.now(clock);
        RefreshToken current = this.refreshTokenRepository.findByTokenHash(hash(token))
                .orElseThrow(() -> new BadRequestException("Invalid refresh token"));
        if (!current.getExpiresAt().isAfter(now)) {
            throw new BadRequestException("Invalid refresh token");
        }
        User user = current.getUser();
        if (user.isBlocked()) {
            throw new BadRequestException("Invalid refresh token");
        }
        UUID familyId = current.getFamilyId();
        boolean consumed = current.getRevokedAt() == null && this.refreshTokenRepository.consume(current.getId(), now) == 1;
        if (!consumed) {
            this.refreshTokenRepository.revokeFamily(familyId, now);
            return null;
        }
        // Sem User-Agent na requisicao de refresh, a sessao mantem o do login.
        String agent = userAgent == null || userAgent.isBlank() ? current.getUserAgent() : userAgent;
        return new Rotation(user, store(user, familyId, agent));
    }

    /** Logout: revoga a familia do token enviado, desde que seja do usuario. De outro usuario ou desconhecido: 400. */
    public void revokeSession(String token, User user) {
        RefreshToken found = this.refreshTokenRepository.findByTokenHashAndUser_Id(hash(token), user.getId())
                .orElseThrow(() -> new BadRequestException("Invalid refresh token"));
        this.refreshTokenRepository.revokeFamily(found.getFamilyId(), Instant.now(clock));
    }

    /** Revoga todas as sessoes do usuario (logout-all e reset de senha). */
    public void revokeAll(User user) {
        this.refreshTokenRepository.revokeAllByUser(user.getId(), Instant.now(clock));
    }

    /**
     * Revoga as outras sessoes do usuario, mantendo a familia do refresh token enviado (a sessao atual).
     * Sem token, ou com token desconhecido/de outro usuario, revoga todas.
     */
    public void revokeOthers(User user, String currentRefreshToken) {
        Instant now = Instant.now(clock);
        if (currentRefreshToken != null && !currentRefreshToken.isBlank()) {
            var current = this.refreshTokenRepository.findByTokenHashAndUser_Id(hash(currentRefreshToken), user.getId())
                    .filter(t -> t.getRevokedAt() == null && t.getExpiresAt().isAfter(now));
            if (current.isPresent()) {
                this.refreshTokenRepository.revokeAllByUserExceptFamily(user.getId(), current.get().getFamilyId(), now);
                return;
            }
        }
        this.refreshTokenRepository.revokeAllByUser(user.getId(), now);
    }

    /** Remove tokens expirados ha mais de 7 dias ou revogados ha mais de 30. Devolve a contagem. */
    public int deleteStale() {
        Instant now = Instant.now(clock);
        return this.refreshTokenRepository.deleteStale(now.minus(EXPIRED_RETENTION), now.minus(REVOKED_RETENTION));
    }

    private String store(User user, UUID familyId, String userAgent) {
        String token = this.refreshTokenJwt.generateToken(user.getEmail(), familyId);
        RefreshToken row = new RefreshToken();
        row.setTokenHash(hash(token));
        row.setFamilyId(familyId);
        row.setUser(user);
        row.setExpiresAt(this.refreshTokenJwt.expiresAt(token));
        row.setUserAgent(truncate(userAgent));
        this.refreshTokenRepository.save(row);
        return token;
    }

    private void enforceSessionLimit(User user) {
        Instant now = Instant.now(clock);
        List<RefreshToken> active = this.refreshTokenRepository
                .findByUserAndRevokedAtIsNullAndExpiresAtAfterOrderByCreatedAtAsc(user, now);
        for (int i = 0; i < active.size() - MAX_ACTIVE_SESSIONS; i++) {
            this.refreshTokenRepository.revokeFamily(active.get(i).getFamilyId(), now);
        }
    }

    private static String truncate(String userAgent) {
        if (userAgent == null) {
            return null;
        }
        return userAgent.length() > USER_AGENT_MAX ? userAgent.substring(0, USER_AGENT_MAX) : userAgent;
    }

    static String hash(String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 indisponivel", e);
        }
    }
}
