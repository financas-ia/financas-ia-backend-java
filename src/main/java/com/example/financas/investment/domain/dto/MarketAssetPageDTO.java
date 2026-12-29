package com.example.financas.investment.domain.dto;

import com.example.financas.investment.domain.entity.MarketAsset;
import com.example.financas.investment.domain.enums.MarketAssetType;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** {@code syncedAt} nulo: o catalogo ainda nao foi carregado por completo. */
public record MarketAssetPageDTO(List<Item> content, int page, int size, long totalElements, int totalPages, Instant syncedAt,
                                 String source, String disclaimer) {

    public record Item(String code, String name, MarketAssetType type, String sector, BigDecimal price, BigDecimal changePercent) {

        public Item(MarketAsset asset) {
            this(asset.getCode(), asset.getName(), asset.getType(), asset.getSector(), asset.getPrice(), asset.getChangePercent());
        }
    }
}
