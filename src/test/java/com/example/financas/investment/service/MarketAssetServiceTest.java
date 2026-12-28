package com.example.financas.investment.service;

import com.example.financas.investment.client.MarketCatalogProvider;
import com.example.financas.investment.domain.dto.Disclaimer;
import com.example.financas.investment.domain.dto.MarketAssetDetailDTO;
import com.example.financas.investment.domain.dto.MarketAssetPageDTO;
import com.example.financas.investment.domain.entity.MarketAsset;
import com.example.financas.investment.domain.enums.MarketAssetType;
import com.example.financas.investment.repository.InvestmentPositionRepository;
import com.example.financas.investment.repository.MarketAssetRepository;
import com.example.financas.shared.exception.NotFoundException;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.transaction.PlatformTransactionManager;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class MarketAssetServiceTest {

    private static final Instant ROW_SYNC = Instant.parse("2026-03-10T22:30:00Z");
    private static final Instant LAST_COMPLETE = Instant.parse("2026-03-09T22:30:00Z");

    private final MarketAssetRepository assets = mock(MarketAssetRepository.class);
    private final InvestmentPositionRepository positions = mock(InvestmentPositionRepository.class);
    private final MarketCatalogService catalog = mock(MarketCatalogService.class);
    private final MarketCatalogProvider provider = mock(MarketCatalogProvider.class);
    private final PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
    private final MarketAssetService service = new MarketAssetService(assets, positions, catalog, provider, transactions);
    private final UUID user = UUID.randomUUID();

    private static MarketAsset asset() {
        return new MarketAsset("MXRF11", "Maxi Renda", "MXRF11 MAXI RENDA", MarketAssetType.REAL_ESTATE_FUND, null,
                new BigDecimal("8.84"), new BigDecimal("0.45"), true, ROW_SYNC, null);
    }

    private void found() {
        when(assets.findByCodeAndActiveTrue("MXRF11")).thenReturn(Optional.of(asset()));
        when(assets.findLastCompleteSync()).thenReturn(LAST_COMPLETE);
        when(provider.source()).thenReturn("brapi.dev");
    }

    @Test
    void list_noFilter_usesAllTypesOrderedByCodeAndRefreshesAfterTheTransaction() {
        when(assets.search(eq("%%"), eq(List.of(MarketAssetType.values())), any()))
                .thenReturn(new PageImpl<>(List.of(asset()), PageRequest.of(1, 1), 3));
        when(assets.findLastCompleteSync()).thenReturn(LAST_COMPLETE);
        when(provider.source()).thenReturn("brapi.dev");

        MarketAssetPageDTO result = service.list(null, null, 1, 1);

        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(assets).search(eq("%%"), any(), pageable.capture());
        assertThat(pageable.getValue()).isEqualTo(PageRequest.of(1, 1, Sort.by("code")));
        assertThat(result.content()).extracting(MarketAssetPageDTO.Item::code).containsExactly("MXRF11");
        assertThat(result.page()).isEqualTo(1);
        assertThat(result.size()).isEqualTo(1);
        assertThat(result.totalElements()).isEqualTo(3);
        assertThat(result.totalPages()).isEqualTo(3);
        assertThat(result.syncedAt()).isEqualTo(LAST_COMPLETE);
        assertThat(result.source()).isEqualTo("brapi.dev");
        assertThat(result.disclaimer()).isEqualTo(Disclaimer.MARKET);
        var order = inOrder(transactions, catalog);
        order.verify(transactions).commit(any());
        order.verify(catalog).refreshIfStale(LAST_COMPLETE);
    }

    @Test
    void list_searchAndType_areNormalizedAndFiltered() {
        when(assets.search(eq("%PETROLEO%"), eq(List.of(MarketAssetType.STOCK)), any()))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 20), 0));

        MarketAssetPageDTO result = service.list("petróleo", MarketAssetType.STOCK, 0, 20);

        assertThat(result.content()).isEmpty();
        assertThat(result.syncedAt()).isNull();
        verify(catalog).refreshIfStale(null);
    }

    @Test
    void detail_lowerCaseCode_returnsTheRowWithItsOwnSyncAndTypeTexts() {
        found();
        when(positions.existsByUserIdAndCodeAndDeletedAtIsNull(user, "MXRF11")).thenReturn(true);

        MarketAssetDetailDTO result = service.detail("mxrf11", user);

        assertThat(result.code()).isEqualTo("MXRF11");
        assertThat(result.syncedAt()).isEqualTo(ROW_SYNC);
        assertThat(result.typeDescription()).isEqualTo(MarketAssetType.REAL_ESTATE_FUND.description());
        assertThat(result.typeRisks()).isEqualTo(MarketAssetType.REAL_ESTATE_FUND.risks());
        assertThat(result.owned()).isTrue();
        assertThat(result.disclaimer()).isEqualTo(Disclaimer.MARKET);
        verify(catalog).refreshIfStale(LAST_COMPLETE);
    }

    @Test
    void detail_assetOnlyOthersHold_isNotOwned() {
        found();

        assertThat(service.detail("MXRF11", user).owned()).isFalse();

        verify(positions).existsByUserIdAndCodeAndDeletedAtIsNull(user, "MXRF11");
    }

    @Test
    void detail_unknownOrInactive_isNotFoundButStillTriggersTheRefresh() {
        assertThatThrownBy(() -> service.detail("XXXX3", user)).isInstanceOf(NotFoundException.class);

        verify(catalog).refreshIfStale(null);
        verifyNoInteractions(positions);
    }
}
