package com.example.financas.investment;

import com.example.financas.config.db.UserContext;
import com.example.financas.investment.client.BrapiClient;
import com.example.financas.investment.client.MarketCatalogProvider.CatalogPage;
import com.example.financas.investment.client.MarketCatalogProvider.Listing;
import com.example.financas.investment.client.MarketCatalogProvider.PricePoint;
import com.example.financas.investment.domain.dto.AssetHistoryDTO;
import com.example.financas.investment.domain.dto.MarketAssetPageDTO;
import com.example.financas.investment.repository.MarketAssetRepository;
import com.example.financas.investment.service.AssetHistoryService;
import com.example.financas.investment.service.MarketAssetService;
import com.example.financas.investment.service.MarketCatalogService;
import com.example.financas.pluggy.PluggyPostgresBase;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Catalogo e historico em PostgreSQL real, com RLS: a aplicacao le, so o sistema grava. A brapi e sempre simulada. */
class MarketAssetIT extends PluggyPostgresBase {

    @MockitoBean
    private BrapiClient brapi;
    @Autowired
    private MarketCatalogService catalogService;
    @Autowired
    private AssetHistoryService historyService;
    @Autowired
    private MarketAssetService assetService;
    @Autowired
    private MarketAssetRepository assetRepository;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private MockMvc mockMvc;

    /** A fonte comeca desligada (o mock responde false em isEnabled); cada teste que precisa dela liga. */
    @BeforeEach
    void source() {
        when(brapi.source()).thenReturn("brapi.dev");
        // O contexto e compartilhado: a tentativa sob demanda de um teste nao pode segurar a do seguinte.
        ((AtomicReference<?>) ReflectionTestUtils.getField(catalogService, "lastAttempt")).set(null);
    }

    @AfterEach
    void clean() {
        owner().update("DELETE FROM asset_price_history");
        owner().update("DELETE FROM market_asset");
        owner().update("DELETE FROM market_data_usage");
        cleanSeed();
    }

    @Test
    void appRole_cannotWriteTheMarketTables() {
        insertAsset("PETR4", "PETR4 PETROLEO");
        owner().update("INSERT INTO asset_price_history (asset_code, trade_date, close) VALUES ('PETR4', '2026-01-05', 10)");
        Person person = seedPerson();

        UserContext.runAs(person.userId(), () -> {
            for (String sql : List.of(
                    "INSERT INTO market_asset (code, name, search_text, type, active, synced_at) "
                            + "VALUES ('AAAA3', 'A', 'A', 'STOCK', true, now())",
                    "UPDATE market_asset SET price = 1",
                    "DELETE FROM market_asset",
                    "INSERT INTO asset_price_history (asset_code, trade_date, close) VALUES ('PETR4', '2026-01-06', 1)",
                    "UPDATE asset_price_history SET close = 1",
                    "DELETE FROM asset_price_history")) {
                assertThatThrownBy(() -> inTx(() -> jdbc.update(sql))).as(sql).isInstanceOf(DataAccessException.class);
            }
            assertThat(inTx(() -> jdbc.queryForObject("SELECT count(*) FROM market_asset", Integer.class))).isEqualTo(1);
            assertThat(inTx(() -> jdbc.queryForObject("SELECT count(*) FROM asset_price_history", Integer.class))).isEqualTo(1);
        });
    }

    @Test
    void completeLoad_publishesAllAndHidesWhoLeftTheList() {
        List<Listing> listings = listings(1002);
        when(brapi.isEnabled()).thenReturn(true);
        pages(listings.subList(0, 501), listings.subList(501, 1002));

        catalogService.refresh();

        assertThat(count("active")).isEqualTo(1002);
        Instant first = lastCompleteSync();
        assertThat(first).isNotNull();

        pages(listings.subList(1, 501), listings.subList(501, 1002));
        catalogService.refresh();

        assertThat(count("active")).isEqualTo(1001);
        assertThat(count("NOT active")).isEqualTo(1);
        assertThat(isActive(listings.getFirst().code())).isFalse();
        assertThat(lastCompleteSync()).isAfter(first);
        assertThat(used("catalog")).isEqualTo(2);
        assertThat(used("requests")).isEqualTo(4);
    }

    @Test
    void secondPageFailing_keepsTheFirstAndHidesNothing() {
        List<Listing> listings = listings(1003);
        when(brapi.isEnabled()).thenReturn(true);
        pages(listings.subList(0, 501), listings.subList(501, 1002));
        catalogService.refresh();
        Instant complete = lastCompleteSync();

        Listing added = listings.get(1002);
        List<Listing> firstPage = new ArrayList<>(listings.subList(1, 501));
        firstPage.add(added);
        when(brapi.page(1)).thenReturn(new CatalogPage(firstPage, true));
        when(brapi.page(2)).thenThrow(new IllegalStateException("falha"));
        catalogService.refresh();

        assertThat(count("active")).isEqualTo(1002);
        assertThat(isActive(added.code())).isFalse();
        assertThat(isActive(listings.getFirst().code())).isTrue();
        assertThat(owner().queryForObject("SELECT count(*) FROM market_asset WHERE synced_at > ?", Integer.class,
                Timestamp.from(complete))).isEqualTo(501);
        assertThat(lastCompleteSync()).isEqualTo(complete);
    }

    @Test
    void twoSimultaneousRequests_startOnlyOneLoad() throws Exception {
        List<Listing> listings = listings(1000);
        CountDownLatch release = new CountDownLatch(1);
        when(brapi.isEnabled()).thenReturn(true);
        when(brapi.page(anyInt())).thenAnswer(invocation -> {
            if (!release.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("pagina nao liberada");
            }
            return new CatalogPage(listings, false);
        });

        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService requests = Executors.newFixedThreadPool(2)) {
            var futures = IntStream.range(0, 2).mapToObj(i -> requests.submit(() -> {
                start.await();
                catalogService.refreshIfStale(null);
                return null;
            })).toList();
            start.countDown();
            for (var future : futures) {
                future.get(10, TimeUnit.SECONDS);
            }
            verify(brapi, timeout(10_000)).page(1);
        } finally {
            release.countDown();
        }
        awaitIdle();

        verify(brapi, times(1)).page(anyInt());
        assertThat(used("catalog")).isEqualTo(1);
        assertThat(count("active")).isEqualTo(1000);
    }

    @Test
    void history_requestLimitReached_changesNoCounter() {
        insertAsset("PETR4", "PETR4 PETROLEO");
        String month = YearMonth.now(ZoneId.of("America/Sao_Paulo")).toString();
        owner().update("INSERT INTO market_data_usage (counter, period, used) VALUES ('requests', ?, 900)", month);
        when(brapi.isEnabled()).thenReturn(true);

        AssetHistoryDTO result = historyService.history("PETR4");

        assertThat(result.status()).isEqualTo(AssetHistoryDTO.Status.UNAVAILABLE);
        verify(brapi, never()).history(anyString());
        assertThat(owner().queryForObject("SELECT count(*) FROM market_data_usage", Integer.class)).isEqualTo(1);
        assertThat(used("requests")).isEqualTo(900);
    }

    @Test
    void history_isFetchedStoredReadAndReplaced() {
        insertAsset("PETR4", "PETR4 PETROLEO");
        when(brapi.isEnabled()).thenReturn(true);
        when(brapi.history("PETR4")).thenReturn(List.of(
                new PricePoint(LocalDate.of(2026, 1, 5), new BigDecimal("10.5")),
                new PricePoint(LocalDate.of(2026, 1, 6), new BigDecimal("11"))));

        assertThat(historyService.history("petr4").status()).isEqualTo(AssetHistoryDTO.Status.PENDING);
        awaitIdle();
        AssetHistoryDTO stored = historyService.history("PETR4");

        assertThat(stored.status()).isEqualTo(AssetHistoryDTO.Status.READY);
        assertThat(stored.fetchedAt()).isNotNull();
        assertThat(stored.points()).extracting(AssetHistoryDTO.Point::date)
                .containsExactly(LocalDate.of(2026, 1, 5), LocalDate.of(2026, 1, 6));
        assertThat(stored.points().getFirst().close()).isEqualByComparingTo("10.5");
        verify(brapi, times(1)).history("PETR4");
        assertThat(used("history:PETR4")).isEqualTo(1);
        assertThat(used("requests")).isEqualTo(1);

        owner().update("UPDATE market_asset SET history_fetched_at = now() - interval '2 days'");
        when(brapi.history("PETR4")).thenReturn(List.of(new PricePoint(LocalDate.of(2026, 1, 7), new BigDecimal("12"))));
        historyService.history("PETR4");
        awaitIdle();

        assertThat(historyService.history("PETR4").points()).extracting(AssetHistoryDTO.Point::date)
                .containsExactly(LocalDate.of(2026, 1, 7));
    }

    @ParameterizedTest
    @CsvSource({"petróleo,PETR4", "PETROLEO,PETR4", "%,ABCD3", "_,ABCD3", "\\,ABCD3"})
    void search_ignoresAccentAndTreatsWildcardsAsText(String search, String expected) {
        insertAsset("PETR4", "PETR4 PETROLEO BRASILEIRO");
        insertAsset("ABCD3", "ABCD3 100% A_B \\ HOLDING");
        Person person = seedPerson();

        UserContext.runAs(person.userId(), () -> assertThat(assetService.list(search, null, 0, 20).content())
                .extracting(MarketAssetPageDTO.Item::code)
                .containsExactly(expected));
    }

    @Test
    void owned_isOnlyTheLoggedUsersActivePosition() {
        insertAsset("PETR4", "PETR4 PETROLEO");
        insertAsset("VALE3", "VALE3 VALE");
        Person person = seedPerson();
        Person other = seedPerson();
        hold(person, "VALE3", true);
        hold(other, "PETR4", false);

        assertThat(ownedBy(person, "PETR4")).isFalse();
        assertThat(ownedBy(person, "VALE3")).isFalse();
        assertThat(ownedBy(other, "PETR4")).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "/PETR4", "/PETR4/history"})
    void routes_withoutLogin_areUnauthorized(String path) throws Exception {
        mockMvc.perform(get("/investments/market/assets" + path)).andExpect(status().isUnauthorized());
    }

    private boolean ownedBy(Person person, String code) {
        AtomicBoolean owned = new AtomicBoolean();
        UserContext.runAs(person.userId(), () -> owned.set(assetService.detail(code, person.userId()).owned()));
        return owned.get();
    }

    private void hold(Person p, String code, boolean deleted) {
        owner().update("INSERT INTO investment_position (id, user_id, type, subtype, code, name, balance, synced_at, deleted_at, created_at, updated_at) "
                + "VALUES (?, ?, 'EQUITY', 'STOCK', ?, 'Ativo', 21, now(), CASE WHEN ? THEN now() END, now(), now())",
                UUID.randomUUID(), p.userId(), code, deleted);
    }

    private void insertAsset(String code, String searchText) {
        owner().update("INSERT INTO market_asset (code, name, search_text, type, price, active, synced_at) "
                + "VALUES (?, 'Ativo', ?, 'STOCK', 10, true, now())", code, searchText);
    }

    /** Codigos validos e diferentes: AAAA3, AAAB3... */
    private static List<Listing> listings(int total) {
        return IntStream.range(0, total).mapToObj(i -> {
            String code = "" + letter(i / 17576) + letter(i / 676) + letter(i / 26) + letter(i) + "3";
            return new Listing(code, "Empresa " + code, "stock", null, BigDecimal.TEN, BigDecimal.ONE);
        }).toList();
    }

    private static char letter(int value) {
        return (char) ('A' + value % 26);
    }

    private void pages(List<Listing> first, List<Listing> second) {
        when(brapi.page(1)).thenReturn(new CatalogPage(first, true));
        when(brapi.page(2)).thenReturn(new CatalogPage(second, false));
    }

    private int count(String condition) {
        return owner().queryForObject("SELECT count(*) FROM market_asset WHERE " + condition, Integer.class);
    }

    private boolean isActive(String code) {
        return owner().queryForObject("SELECT active FROM market_asset WHERE code = ?", Boolean.class, code);
    }

    /** Soma dos periodos do contador (um so, salvo se o teste atravessar a meia-noite). */
    private int used(String counter) {
        return owner().queryForObject("SELECT coalesce(sum(used), 0) FROM market_data_usage WHERE counter = ?",
                Integer.class, counter);
    }

    private Instant lastCompleteSync() {
        return asSystem(() -> assetRepository.findLastCompleteSync());
    }

    /** Espera as tarefas em segundo plano terminarem, para nao vazarem para o teste seguinte. */
    private void awaitIdle() {
        AtomicBoolean loading = (AtomicBoolean) ReflectionTestUtils.getField(catalogService, "running");
        Collection<?> fetching = (Collection<?>) ReflectionTestUtils.getField(historyService, "inProgress");
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        while (loading.get() || !fetching.isEmpty()) {
            assertThat(System.nanoTime()).as("tarefa em segundo plano nao terminou").isLessThan(deadline);
            Thread.onSpinWait();
        }
    }
}
