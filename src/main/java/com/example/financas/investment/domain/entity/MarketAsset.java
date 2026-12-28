package com.example.financas.investment.domain.entity;

import com.example.financas.investment.domain.enums.MarketAssetType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;

/** Ativo do catalogo da B3. Sem dado de usuario. So leitura por JPA: a gravacao e em lote, em {@code MarketDataStore}. */
@Entity
@Table(name = "market_asset")
@Getter
@NoArgsConstructor
@AllArgsConstructor
public class MarketAsset {

    @Id
    @Column(length = 12)
    private String code;

    @Column(nullable = false, length = 160)
    private String name;

    /** Codigo e nome em maiusculas e sem acento. */
    @Column(name = "search_text", nullable = false, length = 180)
    private String searchText;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private MarketAssetType type;

    @Column(length = 80)
    private String sector;

    /** Nulo: a fonte nao informou. */
    @Column(precision = 19, scale = 6)
    private BigDecimal price;

    @Column(name = "change_percent", precision = 12, scale = 4)
    private BigDecimal changePercent;

    @Column(nullable = false)
    private boolean active;

    /** Quando consultamos a fonte, e nao a data do preco (que ela nao informa). */
    @Column(name = "synced_at", nullable = false)
    private Instant syncedAt;

    /** Nulo: historico nunca buscado. */
    @Column(name = "history_fetched_at")
    private Instant historyFetchedAt;
}
