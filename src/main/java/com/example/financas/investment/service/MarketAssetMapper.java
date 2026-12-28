package com.example.financas.investment.service;

import com.example.financas.investment.client.MarketCatalogProvider.Listing;
import com.example.financas.investment.domain.entity.MarketAsset;
import com.example.financas.investment.domain.enums.MarketAssetType;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.Optional;

/** Aplica as regras do catalogo a um item da fonte: tipo aceito, codigo da B3 e nulo que nunca vira zero. */
final class MarketAssetMapper {

    private static final int NAME_LENGTH = 160;
    private static final int SEARCH_LENGTH = 180;
    private static final int SECTOR_LENGTH = 80;

    private MarketAssetMapper() {
    }

    /** Vazio: item fora do catalogo. */
    static Optional<MarketAsset> map(Listing item, Instant syncedAt) {
        if (!B3Ticker.isCode(item.code())) {
            return Optional.empty();
        }
        return MarketAssetType.fromSubType(item.subType()).map(type -> {
            String code = item.code();
            String name = cut(item.name() == null || item.name().isBlank() ? code : item.name().trim(), NAME_LENGTH);
            return new MarketAsset(code, name, cut(SearchText.normalize(code + " " + name), SEARCH_LENGTH), type,
                    item.sector() == null || item.sector().isBlank() ? null : cut(item.sector().trim(), SECTOR_LENGTH),
                    price(item.price()), fit(item.changePercent(), 12, 4), true, syncedAt, null);
        });
    }

    /** Preco como e gravado (6 casas). Ausente, zero ou negativo fica nulo. */
    static BigDecimal price(BigDecimal value) {
        BigDecimal price = fit(value, 19, 6);
        return price == null || price.signum() <= 0 ? null : price;
    }

    /** Valor que nao cabe na coluna e erro da fonte: fica nulo em vez de derrubar o lote. */
    private static BigDecimal fit(BigDecimal value, int precision, int scale) {
        if (value == null) {
            return null;
        }
        BigDecimal scaled = value.setScale(scale, RoundingMode.HALF_UP);
        return scaled.precision() > precision ? null : scaled;
    }

    private static String cut(String text, int max) {
        return text.length() > max ? text.substring(0, max).trim() : text;
    }
}
