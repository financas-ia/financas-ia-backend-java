package com.example.financas.investment.domain.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDate;

/** Preco de fechamento de um ativo em um dia de negociacao. */
@Entity
@Table(name = "asset_price_history")
@IdClass(AssetPriceHistory.Key.class)
@Getter
@NoArgsConstructor
@AllArgsConstructor
public class AssetPriceHistory {

    @Id
    @Column(name = "asset_code", length = 12)
    private String assetCode;

    @Id
    @Column(name = "trade_date")
    private LocalDate tradeDate;

    @Column(nullable = false, precision = 19, scale = 6)
    private BigDecimal close;

    @NoArgsConstructor
    @AllArgsConstructor
    @EqualsAndHashCode
    public static class Key implements Serializable {
        private String assetCode;
        private LocalDate tradeDate;
    }
}
