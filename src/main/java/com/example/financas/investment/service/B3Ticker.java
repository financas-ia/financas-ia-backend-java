package com.example.financas.investment.service;

import com.example.financas.investment.domain.enums.AssetClass;

import java.util.regex.Pattern;

/** Decide quais posicoes tem codigo negociado na B3 (PETR4, HGLG11, B3SA3) e podem ter a cotacao consultada. */
final class B3Ticker {

    private static final Pattern CODE = Pattern.compile("(?:[A-Z]{4}|[A-Z]\\d[A-Z]{2})\\d{1,2}");

    private B3Ticker() {
    }

    static boolean isQuotable(String type, String subtype, String code) {
        AssetClass assetClass = AssetClassMapper.map(type, subtype);
        return code != null && CODE.matcher(code).matches()
                && (assetClass == AssetClass.EQUITIES || assetClass == AssetClass.REAL_ESTATE_FUNDS);
    }
}
