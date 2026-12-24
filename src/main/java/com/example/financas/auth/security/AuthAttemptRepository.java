package com.example.financas.auth.security;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Collection;
import java.util.Optional;
import java.util.UUID;

public interface AuthAttemptRepository extends JpaRepository<AuthAttempt, UUID> {

    Optional<AuthAttempt> findByScopeAndKeyHash(AuthAttemptScope scope, String keyHash);

    /**
     * Incrementa o contador de forma atomica (a linha fica travada ate o commit). Se a janela anterior
     * ja venceu ({@code window_started_at <= cutoff}), a mesma linha e reutilizada e reiniciada em 1 falha.
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = """
            INSERT INTO auth_attempts (id, scope, key_hash, failures, window_started_at, blocked_until, updated_at)
            VALUES (:id, :scope, :keyHash, 1, :now, NULL, :now)
            ON CONFLICT (scope, key_hash) DO UPDATE SET
                failures = CASE WHEN auth_attempts.window_started_at <= :cutoff
                                THEN 1 ELSE auth_attempts.failures + 1 END,
                blocked_until = CASE WHEN auth_attempts.window_started_at <= :cutoff
                                     THEN NULL ELSE auth_attempts.blocked_until END,
                window_started_at = CASE WHEN auth_attempts.window_started_at <= :cutoff
                                         THEN :now ELSE auth_attempts.window_started_at END,
                updated_at = :now
            """, nativeQuery = true)
    void registerFailure(@Param("id") UUID id, @Param("scope") String scope, @Param("keyHash") String keyHash,
                         @Param("now") Instant now, @Param("cutoff") Instant cutoff);

    /** Devolve uma tentativa reservada que nao foi um erro. */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update AuthAttempt a set a.failures = a.failures - 1, a.updatedAt = :now "
            + "where a.scope = :scope and a.keyHash = :keyHash and a.failures > 0")
    int releaseOne(@Param("scope") AuthAttemptScope scope, @Param("keyHash") String keyHash, @Param("now") Instant now);

    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from AuthAttempt a where a.scope = :scope and a.keyHash = :keyHash")
    int deleteByScopeAndKey(@Param("scope") AuthAttemptScope scope, @Param("keyHash") String keyHash);

    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from AuthAttempt a where a.scope in :scopes and a.windowStartedAt < :cutoff")
    int deleteExpired(@Param("scopes") Collection<AuthAttemptScope> scopes, @Param("cutoff") Instant cutoff);
}
