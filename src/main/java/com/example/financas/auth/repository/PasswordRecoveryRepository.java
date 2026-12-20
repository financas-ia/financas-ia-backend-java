package com.example.financas.auth.repository;

import com.example.financas.auth.domain.entity.PasswordRecovery;
import com.example.financas.user.domain.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PasswordRecoveryRepository extends JpaRepository<PasswordRecovery, UUID> {
    Optional<PasswordRecovery> findByTokenAndValidTrue(String token);
    List<PasswordRecovery> findByUserAndValidTrue(User user);

    /** Purga da conta. */
    @Modifying(flushAutomatically = true)
    @Query("delete from PasswordRecovery r where r.user.id = :userId")
    int deleteAllByUserId(@Param("userId") UUID userId);
}
