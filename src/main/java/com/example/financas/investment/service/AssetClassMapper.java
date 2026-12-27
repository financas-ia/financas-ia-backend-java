package com.example.financas.investment.service;

import com.example.financas.investment.domain.enums.AssetClass;

import java.util.Map;

/** Tipo e subtipo da Pluggy para a classe. Subtipo desconhecido vira {@code OTHER}; sem subtipo, vale o tipo. */
public final class AssetClassMapper {

    private static final Map<String, AssetClass> BY_SUBTYPE = Map.ofEntries(
            Map.entry("TREASURY", AssetClass.FIXED_INCOME),
            Map.entry("CDB", AssetClass.FIXED_INCOME),
            Map.entry("LCI", AssetClass.FIXED_INCOME),
            Map.entry("LCA", AssetClass.FIXED_INCOME),
            Map.entry("LF", AssetClass.FIXED_INCOME),
            Map.entry("LC", AssetClass.FIXED_INCOME),
            Map.entry("LIG", AssetClass.FIXED_INCOME),
            Map.entry("RDB", AssetClass.FIXED_INCOME),
            Map.entry("CRI", AssetClass.FIXED_INCOME),
            Map.entry("CRA", AssetClass.FIXED_INCOME),
            Map.entry("DEBENTURES", AssetClass.FIXED_INCOME),
            Map.entry("CORPORATE_DEBT", AssetClass.FIXED_INCOME),
            Map.entry("FIXED_INCOME_FUND", AssetClass.FIXED_INCOME),
            Map.entry("STOCK", AssetClass.EQUITIES),
            Map.entry("BDR", AssetClass.EQUITIES),
            Map.entry("ETF", AssetClass.EQUITIES),
            Map.entry("STOCK_FUND", AssetClass.EQUITIES),
            Map.entry("REAL_ESTATE_FUND", AssetClass.REAL_ESTATE_FUNDS));

    private static final Map<String, AssetClass> BY_TYPE = Map.of(
            "FIXED_INCOME", AssetClass.FIXED_INCOME,
            "EQUITY", AssetClass.EQUITIES,
            "ETF", AssetClass.EQUITIES);

    private AssetClassMapper() {
    }

    public static AssetClass map(String type, String subtype) {
        if (subtype != null && !subtype.isBlank()) {
            return BY_SUBTYPE.getOrDefault(subtype, AssetClass.OTHER);
        }
        return type == null ? AssetClass.OTHER : BY_TYPE.getOrDefault(type, AssetClass.OTHER);
    }
}
