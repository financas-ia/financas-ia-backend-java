package com.example.financas.investment.repository;

import com.example.financas.investment.domain.entity.InvestmentRecommendationItem;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface InvestmentRecommendationItemRepository extends JpaRepository<InvestmentRecommendationItem, UUID> {

    List<InvestmentRecommendationItem> findByRecommendationIdInAndDeletedAtIsNullOrderByPositionAsc(Collection<UUID> recommendationIds);

    @Modifying
    @Query(value = "UPDATE investment_recommendation_item SET user_id = NULL, deleted_at = coalesce(deleted_at, :now) "
            + "WHERE user_id = :userId", nativeQuery = true)
    int anonymizeByUserId(@Param("userId") UUID userId, @Param("now") Instant now);
}
