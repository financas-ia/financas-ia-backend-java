package com.example.financas.investment.domain.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/** Ultima cotacao conhecida. O valor usado numa recomendacao e copiado para o registro dela. */
@Entity
@Table(name = "asset_quote")
@Getter
@NoArgsConstructor
@AllArgsConstructor
public class AssetQuote {

    @Id
    @Column(name = "asset_code", length = 12)
    private String assetCode;

    @Column(nullable = false, precision = 19, scale = 6)
    private BigDecimal price;

    @Column(name = "quoted_at", nullable = false)
    private LocalDate quotedAt;

    @Column(nullable = false, length = 60)
    private String source;

    @Column(name = "fetched_at", nullable = false)
    private Instant fetchedAt;
}
