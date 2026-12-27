package com.example.financas.investment.domain.entity;

import com.example.financas.config.interfaces.UuidV7;
import com.example.financas.investment.domain.enums.AllocationStatus;
import com.example.financas.investment.domain.enums.AssetClass;
import com.example.financas.investment.domain.enums.RecommendationItemKind;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.Immutable;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Classe, ativo ou indicador de uma recomendacao, copiado no momento em que ela foi feita. {@code amount} e a cotacao (ativo)
 * ou o valor do indicador; vem sempre do banco, nunca do modelo.
 */
@Entity
@Immutable
@Table(name = "investment_recommendation_item")
@Getter
@Setter
@NoArgsConstructor
@EntityListeners(AuditingEntityListener.class)
public class InvestmentRecommendationItem {

    @Id
    @UuidV7
    private UUID id;

    @Column(name = "recommendation_id", nullable = false)
    private UUID recommendationId;

    @Column(name = "user_id")
    private UUID userId;

    @Column(name = "position", nullable = false)
    private int position;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private RecommendationItemKind kind;

    @Column(nullable = false, length = 30)
    private String code;

    @Column(nullable = false, length = 120)
    private String label;

    @Enumerated(EnumType.STRING)
    @Column(name = "asset_class", length = 30)
    private AssetClass assetClass;

    @Column(nullable = false)
    private boolean recommended;

    @Enumerated(EnumType.STRING)
    @Column(name = "allocation_status", length = 20)
    private AllocationStatus allocationStatus;

    @Column(name = "current_percent", precision = 7, scale = 2)
    private BigDecimal currentPercent;

    @Column(name = "min_percent", precision = 7, scale = 2)
    private BigDecimal minPercent;

    @Column(name = "max_percent", precision = 7, scale = 2)
    private BigDecimal maxPercent;

    @Column(precision = 19, scale = 6)
    private BigDecimal amount;

    @Column(name = "reference_date")
    private LocalDate referenceDate;

    @Column(length = 60)
    private String source;

    @Column(length = 1000)
    private String rationale;

    @Column(length = 1000)
    private String risks;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
}
