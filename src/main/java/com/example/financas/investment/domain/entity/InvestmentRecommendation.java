package com.example.financas.investment.domain.entity;

import com.example.financas.config.interfaces.UuidV7;
import com.example.financas.investment.domain.enums.AssetsStatus;
import com.example.financas.investment.domain.enums.RiskProfile;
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
import java.util.UUID;

/** Registro do que foi recomendado e com base em que. Nao editavel: o papel da aplicacao nem tem UPDATE na tabela. */
@Entity
@Immutable
@Table(name = "investment_recommendation")
@Getter
@Setter
@NoArgsConstructor
@EntityListeners(AuditingEntityListener.class)
public class InvestmentRecommendation {

    @Id
    @UuidV7
    private UUID id;

    @Column(name = "user_id")
    private UUID userId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private RiskProfile profile;

    @Column(name = "portfolio_total", nullable = false, precision = 19, scale = 2)
    private BigDecimal portfolioTotal;

    /** Carteira dentro das faixas: nenhuma classe indicada e nenhuma chamada ao modelo. */
    @Column(nullable = false)
    private boolean balanced;

    @Enumerated(EnumType.STRING)
    @Column(name = "assets_status", nullable = false, length = 30)
    private AssetsStatus assetsStatus;

    @Column(length = 100)
    private String model;

    @Column(name = "prompt_version", nullable = false, length = 30)
    private String promptVersion;

    @Column(name = "disclaimer_version", nullable = false, length = 30)
    private String disclaimerVersion;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
}
