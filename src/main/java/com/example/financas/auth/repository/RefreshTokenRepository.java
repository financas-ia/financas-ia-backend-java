package com.example.financas.auth.repository;

import com.example.financas.auth.domain.entity.RefreshToken;
import com.example.financas.user.domain.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Todos os metodos exigem transacao ativa (com RLS ligado, sem transacao o banco devolve zero linhas):
 * os services chamam dentro de {@code TransactionTemplate} ou {@code @Transactional}.
 */
public interface RefreshTokenRepository extends JpaRepository<RefreshToken, UUID> {

    Optional<RefreshToken> findByTokenHash(String tokenHash);

    Optional<RefreshToken> findByTokenHashAndUser_Id(String tokenHash, UUID userId);

    /** Sessoes ativas do usuario, da mais antiga para a mais recente. */
    List<RefreshToken> findByUserAndRevokedAtIsNullAndExpiresAtAfterOrderByCreatedAtAsc(User user, Instant now);

    /** Marca como usado/revogado so se ainda estiver ativo (atomico: so uma requisicao concorrente vence). */
    @Modifying(flushAutomatically = true)
    @Query("update RefreshToken t set t.revokedAt = :now, t.lastUsedAt = :now where t.id = :id and t.revokedAt is null")
    int consume(@Param("id") UUID id, @Param("now") Instant now);

    @Modifying(flushAutomatically = true)
    @Query("update RefreshToken t set t.revokedAt = :now where t.familyId = :familyId and t.revokedAt is null")
    int revokeFamily(@Param("familyId") UUID familyId, @Param("now") Instant now);

    @Modifying(flushAutomatically = true)
    @Query("update RefreshToken t set t.revokedAt = :now where t.user.id = :userId and t.revokedAt is null")
    int revokeAllByUser(@Param("userId") UUID userId, @Param("now") Instant now);

    /** Revoga as sessoes ativas do usuario, menos a familia informada (a sessao atual). */
    @Modifying(flushAutomatically = true)
    @Query("update RefreshToken t set t.revokedAt = :now where t.user.id = :userId and t.familyId <> :familyId and t.revokedAt is null")
    int revokeAllByUserExceptFamily(@Param("userId") UUID userId, @Param("familyId") UUID familyId, @Param("now") Instant now);

    /** Purga da conta: apaga todas as sessoes do usuario. */
    @Modifying(flushAutomatically = true)
    @Query("delete from RefreshToken t where t.user.id = :userId")
    int deleteAllByUserId(@Param("userId") UUID userId);

    @Modifying(flushAutomatically = true)
    @Query("delete from RefreshToken t where t.expiresAt < :expiredBefore or (t.revokedAt is not null and t.revokedAt < :revokedBefore)")
    int deleteStale(@Param("expiredBefore") Instant expiredBefore, @Param("revokedBefore") Instant revokedBefore);
}
