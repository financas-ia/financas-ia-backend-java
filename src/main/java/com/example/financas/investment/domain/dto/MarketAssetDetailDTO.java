package com.example.financas.investment.domain.dto;

import com.example.financas.investment.domain.entity.MarketAsset;
import com.example.financas.investment.domain.enums.MarketAssetType;

import java.math.BigDecimal;
import java.time.Instant;

/** {@code syncedAt} e o do proprio ativo; {@code owned} diz se a pessoa logada tem o codigo em uma posicao ativa. */
public record MarketAssetDetailDTO(String code, String name, MarketAssetType type, String sector, BigDecimal price,
                                   BigDecimal changePercent, Instant syncedAt, String typeDescription, String typeRisks,
                                   boolean owned, String source, String disclaimer) {

    public MarketAssetDetailDTO(MarketAsset asset, boolean owned, String source) {
        this(asset.getCode(), asset.getName(), asset.getType(), asset.getSector(), asset.getPrice(), asset.getChangePercent(),
                asset.getSyncedAt(), asset.getType().description(), asset.getType().risks(), owned, source, Disclaimer.MARKET);
    }
}
