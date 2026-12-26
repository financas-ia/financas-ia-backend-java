package com.example.financas.auth.repository;

import com.example.financas.auth.domain.entity.PasswordRecovery;
import com.example.financas.user.domain.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PasswordRecoveryRepository extends JpaRepository<PasswordRecovery, UUID> {
    Optional<PasswordRecovery> findFirstByUserAndValidTrueOrderByCreatedAtDesc(User user);
    List<PasswordRecovery> findByUserAndValidTrue(User user);

    /** Consome uma tentativa; 0 se o codigo nao esta mais ativo ou ja esgotou o limite. */
    @Modifying(flushAutomatically = true)
    @Query("update PasswordRecovery r set r.attempts = r.attempts + 1, r.updatedAt = :now "
            + "where r.id = :id and r.valid = true and r.attempts < :maxAttempts")
    int registerAttempt(@Param("id") UUID id, @Param("maxAttempts") int maxAttempts, @Param("now") Instant now);

    /** Uso unico: so uma requisicao consegue marcar o codigo como usado. */
    @Modifying(flushAutomatically = true)
    @Query("update PasswordRecovery r set r.valid = false, r.usedAt = :now, r.updatedAt = :now "
            + "where r.id = :id and r.valid = true")
    int consume(@Param("id") UUID id, @Param("now") Instant now);

    /** Purga da conta. */
    @Modifying(flushAutomatically = true)
    @Query("delete from PasswordRecovery r where r.user.id = :userId")
    int deleteAllByUserId(@Param("userId") UUID userId);
}
