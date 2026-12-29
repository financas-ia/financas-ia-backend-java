package com.example.financas.investment.service;

import com.example.financas.investment.client.MarketCatalogProvider;
import com.example.financas.investment.domain.dto.AssetHistoryDTO;
import com.example.financas.investment.domain.dto.AssetHistoryDTO.Point;
import com.example.financas.investment.domain.dto.AssetHistoryDTO.Status;
import com.example.financas.investment.domain.dto.MentionedAssetsDTO;
import com.example.financas.investment.domain.dto.MentionedAssetsDTO.Asset;
import com.example.financas.investment.domain.entity.MarketAsset;
import com.example.financas.investment.domain.enums.MarketAssetType;
import com.example.financas.investment.repository.MarketAssetRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;
import org.springframework.transaction.PlatformTransactionManager;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class MentionedAssetServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-28T15:00:00Z");
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 28);

    private final MarketAssetRepository assets = mock(MarketAssetRepository.class);
    private final AssetHistoryService history = mock(AssetHistoryService.class);
    private final MarketCatalogService catalog = mock(MarketCatalogService.class);
    private final MarketCatalogProvider provider = mock(MarketCatalogProvider.class);
    private final PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
    private final MentionedAssetService service = new MentionedAssetService(assets, history, catalog, provider,
            transactions, Clock.fixed(NOW, ZoneOffset.UTC));

    @BeforeEach
    void setup() {
        when(provider.source()).thenReturn("brapi.dev");
        when(history.history(anyString())).thenAnswer(i -> historyOf(i.getArgument(0), Status.UNAVAILABLE));
    }

    private static AssetHistoryDTO historyOf(String code, Status status, Point... points) {
        return new AssetHistoryDTO(code, status, Arrays.asList(points), NOW, "brapi.dev");
    }

    private static Point point(int daysAgo, String close) {
        return new Point(TODAY.minusDays(daysAgo), new BigDecimal(close));
    }

    private static MarketAsset asset(String code, String price, Instant syncedAt) {
        return new MarketAsset(code, "Empresa " + code, code, MarketAssetType.STOCK, null,
                price == null ? null : new BigDecimal(price), null, true, syncedAt, null);
    }

    private void stock(String code) {
        when(assets.findByCodeAndActiveTrue(code)).thenReturn(Optional.of(asset(code, "10", NOW)));
    }

    private void company(String root, String... codes) {
        when(assets.findByCodeStartingWithAndTypeAndActiveTrue(root, MarketAssetType.STOCK))
                .thenReturn(Arrays.stream(codes).map(c -> asset(c, "10", NOW)).toList());
    }

    private MentionedAssetsDTO find(String question) {
        return service.find(question, List.of());
    }

    @Test
    void find_companyName_returnsAllCodesOfTheRootInOrder() {
        company("PETR", "PETR4", "PETR3");

        MentionedAssetsDTO result = find("como esta a petrobras");

        assertThat(result.assets()).extracting(Asset::code).containsExactly("PETR3", "PETR4");
        assertThat(result.truncated()).isFalse();
        assertThat(result.fromPreviousQuestion()).isFalse();
    }

    @Test
    void find_longerCodeSharingThePrefix_isIgnored() {
        company("VALE", "VALE3", "VALEX3");

        assertThat(find("como está a Vale?").assets()).extracting(Asset::code).containsExactly("VALE3");
    }

    @ParameterizedTest
    @ValueSource(strings = {"vale a pena investir?", "quanto vale minha carteira?", "IPCA15"})
    void find_noAssetCited_asksNoHistory(String question) {
        assertThat(find(question)).isEqualTo(MentionedAssetsDTO.NONE);

        verifyNoInteractions(history, assets);
    }

    @Test
    void find_moreThanThreeCodes_returnsThreeAndMarksTheCut() {
        stock("HGLG11");
        company("PETR", "PETR3", "PETR4");
        company("ITUB", "ITUB3", "ITUB4");

        MentionedAssetsDTO result = find("petrobras, HGLG11 e itaú");

        assertThat(result.assets()).extracting(Asset::code).containsExactly("HGLG11", "PETR3", "PETR4");
        assertThat(result.truncated()).isTrue();
    }

    @Test
    void find_manyCodes_queriesOnlyUpToTheCut() {
        String codes = IntStream.range(0, 100).mapToObj(i -> "AB" + (char) ('A' + i / 26) + (char) ('A' + i % 26) + "3")
                .collect(Collectors.joining(" "));

        MentionedAssetsDTO result = find(codes + " petrobras e vale");

        assertThat(result.assets()).extracting(Asset::code).containsExactly("ABAA3", "ABAB3", "ABAC3");
        assertThat(result.truncated()).isTrue();
        verify(assets, times(MentionedAssetService.MAX_ASSETS + 1)).findByCodeAndActiveTrue(anyString());
        verify(assets, never()).findByCodeStartingWithAndTypeAndActiveTrue(anyString(), any());
    }

    @Test
    void find_history_isReadAfterTheTransactionIsClosed() {
        stock("PETR4");

        find("PETR4");

        InOrder order = inOrder(transactions, history);
        order.verify(transactions).commit(any());
        order.verify(history).history("PETR4");
    }

    @Test
    void find_unknownCode_isReportedAsNotFoundWithoutHistory() {
        MentionedAssetsDTO result = find("e o ABCD3?");

        assertThat(result.assets()).containsExactly(Asset.notFound("ABCD3"));
        verifyNoInteractions(history);
    }

    @Test
    void find_closes_computesChangeAndExtremesWithDates() {
        stock("PETR4");
        when(history.history("PETR4")).thenReturn(historyOf("PETR4", Status.READY,
                point(40, "10.00"), point(10, "8.00"), point(1, "11.00")));

        MentionedAssetsDTO.History result = find("PETR4").assets().getFirst().history();

        assertThat(result.first()).isEqualTo(point(40, "10.00"));
        assertThat(result.last()).isEqualTo(point(1, "11.00"));
        assertThat(result.periodChange()).isEqualByComparingTo("10.00");
        assertThat(result.monthChange()).isEqualByComparingTo("10.00");
        assertThat(result.min()).isEqualTo(point(10, "8.00"));
        assertThat(result.max()).isEqualTo(point(1, "11.00"));
        assertThat(result.outdated()).isFalse();
    }

    @Test
    void find_monthChange_usesTheLastCloseThirtyDaysBeforeTheLatest() {
        stock("PETR4");
        when(history.history("PETR4")).thenReturn(historyOf("PETR4", Status.READY,
                point(60, "5.00"), point(31, "20.00"), point(30, "30.00"), point(1, "22.00")));

        assertThat(find("PETR4").assets().getFirst().history().monthChange()).isEqualByComparingTo("10.00");
    }

    @Test
    void find_noCloseThirtyDaysBack_hasNoMonthChange() {
        stock("PETR4");
        when(history.history("PETR4")).thenReturn(historyOf("PETR4", Status.READY, point(10, "10"), point(6, "9")));

        MentionedAssetsDTO.History result = find("PETR4").assets().getFirst().history();

        assertThat(result.monthChange()).isNull();
        assertThat(result.periodChange()).isEqualByComparingTo("-10.00");
        assertThat(result.outdated()).isTrue();
    }

    @Test
    void find_singleClose_hasNoChange() {
        stock("PETR4");
        when(history.history("PETR4")).thenReturn(historyOf("PETR4", Status.READY, point(1, "10")));

        MentionedAssetsDTO.History result = find("PETR4").assets().getFirst().history();

        assertThat(result.periodChange()).isNull();
        assertThat(result.monthChange()).isNull();
    }

    @ParameterizedTest
    @EnumSource(names = {"PENDING", "UNAVAILABLE"})
    void find_historyWithoutPoints_keepsStatusWithoutChange(Status status) {
        stock("PETR4");
        when(history.history("PETR4")).thenReturn(historyOf("PETR4", status));

        MentionedAssetsDTO.History result = find("PETR4").assets().getFirst().history();

        assertThat(result.status()).isEqualTo(status);
        assertThat(result.periodChange()).isNull();
        assertThat(result.first()).isNull();
    }

    @ParameterizedTest
    @CsvSource({"6, true", "5, false"})
    void find_oldPrice_isMarkedAsOutdatedAfterFiveDays(int days, boolean outdated) {
        when(assets.findByCodeAndActiveTrue("PETR4"))
                .thenReturn(Optional.of(asset("PETR4", null, NOW.minus(days, ChronoUnit.DAYS))));

        Asset result = find("PETR4").assets().getFirst();

        assertThat(result.priceOutdated()).isEqualTo(outdated);
        assertThat(result.price()).isNull();
        assertThat(result.changePercent()).isNull();
    }

    @Test
    void find_historyFails_keepsPriceAndMarksHistoryUnavailable() {
        stock("PETR4");
        when(history.history("PETR4")).thenThrow(new IllegalStateException("fora"));

        Asset result = find("PETR4").assets().getFirst();

        assertThat(result.price()).isEqualByComparingTo("10");
        assertThat(result.history().status()).isEqualTo(Status.UNAVAILABLE);
    }

    @Test
    void find_followUp_usesTheMostRecentQuestionThatCitedAnAsset() {
        company("PETR", "PETR4");
        stock("HGLG11");

        MentionedAssetsDTO result = service.find("e nos últimos 3 meses?",
                List.of("e o HGLG11?", "como está a petrobras", "obrigado"));

        assertThat(result.assets()).extracting(Asset::code).containsExactly("PETR4");
        assertThat(result.fromPreviousQuestion()).isTrue();
    }

    @Test
    void find_currentQuestionCitesAsset_ignoresPrevious() {
        stock("HGLG11");

        MentionedAssetsDTO result = service.find("e o HGLG11?", List.of("como está a petrobras"));

        assertThat(result.assets()).extracting(Asset::code).containsExactly("HGLG11");
        assertThat(result.fromPreviousQuestion()).isFalse();
    }

    @Test
    void find_assetCited_requestsCatalogRefreshIfStale() {
        stock("PETR4");
        when(assets.findLastCompleteSync()).thenReturn(NOW);

        find("PETR4");

        verify(catalog).refreshIfStale(NOW);
    }
}
