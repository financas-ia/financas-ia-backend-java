package com.example.financas.investment.service;

import com.example.financas.investment.client.MarketCatalogProvider.Listing;
import com.example.financas.investment.domain.entity.MarketAsset;
import com.example.financas.investment.domain.enums.MarketAssetType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class MarketAssetMapperTest {

    private static final Instant NOW = Instant.parse("2026-12-28T22:30:05Z");

    private static Listing listing(String code, String name, String subType) {
        return new Listing(code, name, subType, " ", null, null);
    }

    @Test
    void map_validItem_buildsSearchTextWithoutAccents() {
        MarketAsset asset = MarketAssetMapper.map(new Listing("PETR4", "Petróleo  Brasileiro", "stock", "Petróleo",
                new BigDecimal("41.14"), new BigDecimal("-0.24")), NOW).orElseThrow();

        assertThat(asset.getType()).isEqualTo(MarketAssetType.STOCK);
        assertThat(asset.getSearchText()).isEqualTo("PETR4 PETROLEO BRASILEIRO");
        assertThat(asset.getPrice()).isEqualByComparingTo("41.14");
        assertThat(asset.getChangePercent()).isEqualByComparingTo("-0.24");
        assertThat(asset.getSyncedAt()).isEqualTo(NOW);
    }

    @ParameterizedTest
    @ValueSource(strings = {"PETR4F", "petr4", "03BK11", "PETR", "PETR411", "^BVSP"})
    void map_codeOutsideTheB3Format_isIgnored(String code) {
        assertThat(MarketAssetMapper.map(listing(code, "x", "stock"), NOW)).isEmpty();
    }

    @Test
    void map_unsupportedType_isIgnored() {
        assertThat(MarketAssetMapper.map(listing("SNAG11", "x", "fi-agro"), NOW)).isEmpty();
        assertThat(MarketAssetMapper.map(listing("SNAG11", "x", null), NOW)).isEmpty();
    }

    @Test
    void map_missingFields_stayNullAndNameFallsBackToTheCode() {
        MarketAsset asset = MarketAssetMapper.map(listing("MXRF11", " ", "fii"), NOW).orElseThrow();

        assertThat(asset.getName()).isEqualTo("MXRF11");
        assertThat(asset.getSector()).isNull();
        assertThat(asset.getPrice()).isNull();
        assertThat(asset.getChangePercent()).isNull();
    }

    @Test
    void map_longNameThatGrowsInUpperCase_fitsTheColumns() {
        MarketAsset asset = MarketAssetMapper.map(listing("MXRF11", "ß".repeat(300), "fii"), NOW).orElseThrow();

        assertThat(asset.getName()).hasSize(160);
        assertThat(asset.getSearchText()).hasSize(180);
    }

    @ParameterizedTest
    @CsvSource({"0,", "-1,", "0.0000001,", "99999999999999,", "1.23456789,1.234568"})
    void price_invalidIsNullAndValidHasSixPlaces(BigDecimal value, BigDecimal expected) {
        assertThat(MarketAssetMapper.price(value)).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource({"petróleo,%PETROLEO%", "PETROLEO,%PETROLEO%", "' a  b ',%A B%", "%,%!%%", "_,%!_%", "!,%!!%", "\\,%\\%", ",%%"})
    void likePattern_wildcardsBecomePlainText(String search, String expected) {
        assertThat(SearchText.likePattern(search)).isEqualTo(expected);
    }
}
