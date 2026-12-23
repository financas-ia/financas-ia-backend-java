package com.example.financas.auth.repository;

import com.example.financas.auth.domain.entity.EmailVerificationToken;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface EmailVerificationTokenRepository extends JpaRepository<EmailVerificationToken, UUID> {
    Optional<EmailVerificationToken> findByTokenHash(String tokenHash);

    /** Token usado, reenvio ou purga da conta. */
    @Modifying(flushAutomatically = true)
    @Query("delete from EmailVerificationToken t where t.userId = :userId")
    int deleteAllByUserId(@Param("userId") UUID userId);
}
