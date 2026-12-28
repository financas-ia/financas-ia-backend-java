package com.example.financas.investment.domain.enums;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class MarketAssetTypeTest {

    @ParameterizedTest
    @CsvSource({"stock,STOCK", "unit,STOCK", "fii,REAL_ESTATE_FUND", "etf,ETF", "bdr,BDR", "BDR,BDR",
            "fi-agro,", "fi-infra,", "fip,", "fidc,", "warrant,", "'',", ","})
    void fromSubType_knownAndUnknown_mapsOnlyTheFourTypes(String subType, MarketAssetType expected) {
        assertThat(MarketAssetType.fromSubType(subType).orElse(null)).isEqualTo(expected);
    }
}
