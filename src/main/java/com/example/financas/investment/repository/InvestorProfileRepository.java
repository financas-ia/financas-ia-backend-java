package com.example.financas.investment.repository;

import com.example.financas.investment.domain.entity.InvestorProfile;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface InvestorProfileRepository extends JpaRepository<InvestorProfile, UUID> {

    Optional<InvestorProfile> findByUserIdAndDeletedAtIsNull(UUID userId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update InvestorProfile p set p.deletedAt = :now, p.updatedAt = :now where p.userId = :userId and p.deletedAt is null")
    int softDeleteActive(@Param("userId") UUID userId, @Param("now") Instant now);

    /** Purga: ficam so o perfil calculado e as datas. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update InvestorProfile p set p.userId = null, p.objective = null, p.horizon = null, p.lossReaction = null, "
            + "p.experience = null, p.capacity = null, p.emergencyReserve = null, "
            + "p.deletedAt = coalesce(p.deletedAt, :now), p.updatedAt = :now where p.userId = :userId")
    int anonymizeByUserId(@Param("userId") UUID userId, @Param("now") Instant now);
}
