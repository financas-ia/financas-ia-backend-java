package com.example.financas.investment.repository;

import com.example.financas.investment.domain.entity.InvestmentRecommendation;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface InvestmentRecommendationRepository extends JpaRepository<InvestmentRecommendation, UUID> {

    Page<InvestmentRecommendation> findByUserIdAndDeletedAtIsNull(UUID userId, Pageable pageable);

    Optional<InvestmentRecommendation> findFirstByUserIdAndDeletedAtIsNullOrderByCreatedAtDescIdDesc(UUID userId);

    /** SQL nativo: a entidade e imutavel. So o papel de sistema tem UPDATE. */
    @Modifying
    @Query(value = "UPDATE investment_recommendation SET user_id = NULL, deleted_at = coalesce(deleted_at, :now) "
            + "WHERE user_id = :userId", nativeQuery = true)
    int anonymizeByUserId(@Param("userId") UUID userId, @Param("now") Instant now);
}
