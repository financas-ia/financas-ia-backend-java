package com.example.financas.auth.repository;

import com.example.financas.auth.domain.entity.TwoFactorCode;
import com.example.financas.user.domain.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface TwoFactorCodeRepository extends JpaRepository<TwoFactorCode, Long> {
    List<TwoFactorCode> findByUserAndValidTrue(User user);

    /** Purga da conta. */
    @Modifying(flushAutomatically = true)
    @Query("delete from TwoFactorCode c where c.user.id = :userId")
    int deleteAllByUserId(@Param("userId") UUID userId);

    /** Consome o codigo de forma atomica: so uma requisicao concorrente recebe 1; a outra recebe 0. */
    @Transactional
    @Modifying(flushAutomatically = true)
    @Query("update TwoFactorCode c set c.valid = false, c.updatedAt = :now where c.id = :id and c.valid = true")
    int consume(@Param("id") Long id, @Param("now") Instant now);
}
