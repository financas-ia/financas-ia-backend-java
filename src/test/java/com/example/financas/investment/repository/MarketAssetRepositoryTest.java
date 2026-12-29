package com.example.financas.investment.repository;

import com.example.financas.investment.client.MarketCatalogProvider;
import com.example.financas.investment.domain.dto.MarketAssetPageDTO;
import com.example.financas.investment.domain.entity.InvestmentPosition;
import com.example.financas.investment.domain.entity.MarketAsset;
import com.example.financas.investment.domain.enums.MarketAssetType;
import com.example.financas.investment.service.MarketAssetService;
import com.example.financas.investment.service.MarketCatalogService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Consultas do catalogo em H2, passando pelo service para usar o mesmo padrao de busca da rota. */
@DataJpaTest
@ActiveProfiles("test")
@Import(MarketAssetService.class)
class MarketAssetRepositoryTest {

    private static final Instant OLD = Instant.parse("2026-03-09T22:30:00Z");
    private static final Instant NEW = Instant.parse("2026-03-10T22:30:00Z");

    @MockitoBean
    private MarketCatalogService catalogService;
    @MockitoBean
    private MarketCatalogProvider provider;
    @Autowired
    private MarketAssetService service;
    @Autowired
    private MarketAssetRepository assets;
    @Autowired
    private InvestmentPositionRepository positions;

    @BeforeEach
    void seed() {
        save("PETR4", "PETR4 PETROLEO BRASILEIRO", MarketAssetType.STOCK, true, NEW);
        save("BOVA11", "BOVA11 ISHARES 100% IBOVESPA", MarketAssetType.ETF, true, NEW);
        save("ABCD3", "ABCD3 EMPRESA_X \\ HOLDING", MarketAssetType.STOCK, true, OLD);
        save("ZZZZ3", "ZZZZ3 PETROLEO ANTIGO", MarketAssetType.STOCK, false, OLD.minusSeconds(60));
    }

    @Test
    void findByCodeStartingWithAndTypeAndActiveTrue_returnsOnlyActiveAssetsOfTheRootAndType() {
        save("PETR3", "PETR3 PETROLEO", MarketAssetType.STOCK, true, NEW);
        save("PETR34", "PETR34 RECIBO", MarketAssetType.BDR, true, NEW);
        save("PETR11", "PETR11 ANTIGO", MarketAssetType.STOCK, false, OLD);

        assertThat(assets.findByCodeStartingWithAndTypeAndActiveTrue("PETR", MarketAssetType.STOCK))
                .extracting(MarketAsset::getCode).containsExactlyInAnyOrder("PETR3", "PETR4");
    }

    private void save(String code, String searchText, MarketAssetType type, boolean active, Instant syncedAt) {
        assets.saveAndFlush(new MarketAsset(code, searchText, searchText, type, null, BigDecimal.TEN, null, active, syncedAt, null));
    }

    private List<String> codes(String search, MarketAssetType type) {
        return service.list(search, type, 0, 20).content().stream().map(MarketAssetPageDTO.Item::code).toList();
    }

    @ParameterizedTest
    @ValueSource(strings = {"petróleo", "PETROLEO", "Petróleo", "petr4"})
    void search_ignoresAccentAndCaseAndSkipsInactive(String search) {
        assertThat(codes(search, null)).containsExactly("PETR4");
    }

    @ParameterizedTest
    @CsvSource({"%,BOVA11", "_,ABCD3", "\\,ABCD3"})
    void search_wildcardsAreOrdinaryText(String search, String expected) {
        assertThat(codes(search, null)).containsExactly(expected);
    }

    @Test
    void search_noFilter_isOrderedByCodeAndPaged() {
        assertThat(codes(null, null)).containsExactly("ABCD3", "BOVA11", "PETR4");
        MarketAssetPageDTO second = service.list(null, null, 1, 2);
        assertThat(second.content()).extracting(MarketAssetPageDTO.Item::code).containsExactly("PETR4");
        assertThat(second.totalElements()).isEqualTo(3);
        assertThat(second.totalPages()).isEqualTo(2);
    }

    @Test
    void search_byType() {
        assertThat(codes(null, MarketAssetType.STOCK)).containsExactly("ABCD3", "PETR4");
        assertThat(codes(null, MarketAssetType.BDR)).isEmpty();
    }

    @Test
    void findLastCompleteSync_isTheOldestActiveRow() {
        assertThat(assets.findLastCompleteSync()).isEqualTo(OLD);

        assets.deleteAll();

        assertThat(assets.findLastCompleteSync()).isNull();
    }

    @Test
    void exists_onlyTheUsersActivePosition() {
        UUID user = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        hold(user, "PETR4", null);
        hold(user, "BOVA11", NEW);
        hold(other, "ABCD3", null);

        assertThat(positions.existsByUserIdAndCodeAndDeletedAtIsNull(user, "PETR4")).isTrue();
        assertThat(positions.existsByUserIdAndCodeAndDeletedAtIsNull(user, "BOVA11")).isFalse();
        assertThat(positions.existsByUserIdAndCodeAndDeletedAtIsNull(user, "ABCD3")).isFalse();
    }

    private void hold(UUID user, String code, Instant deletedAt) {
        InvestmentPosition position = new InvestmentPosition();
        position.setUserId(user);
        position.setType("EQUITY");
        position.setCode(code);
        position.setName("Ativo");
        position.setBalance(BigDecimal.ONE);
        position.setSyncedAt(NEW);
        position.setDeletedAt(deletedAt);
        positions.saveAndFlush(position);
    }
}
