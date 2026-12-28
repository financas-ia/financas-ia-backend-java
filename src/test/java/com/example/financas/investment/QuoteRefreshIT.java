package com.example.financas.investment;

import com.example.financas.config.db.UserContext;
import com.example.financas.investment.client.BrapiClient;
import com.example.financas.investment.client.MarketQuoteProvider;
import com.example.financas.investment.repository.AssetQuoteRepository;
import com.example.financas.investment.service.PortfolioQuoteService;
import com.example.financas.investment.service.QuoteRefreshService;
import com.example.financas.pluggy.PluggyPostgresBase;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/** Ativos das carteiras, cotacoes e contador em PostgreSQL real: a aplicacao le, so o sistema grava. */
class QuoteRefreshIT extends PluggyPostgresBase {

    @MockitoBean
    private BrapiClient provider;
    @Autowired
    private QuoteRefreshService refreshService;
    @Autowired
    private PortfolioQuoteService quoteService;
    @Autowired
    private AssetQuoteRepository quoteRepository;
    @Autowired
    private JdbcTemplate jdbc;

    private Person person;
    private Person other;

    @BeforeEach
    void seed() {
        person = seedPerson();
        other = seedPerson();
        hold(person, "PETR4", false);
        hold(other, "PETR4", false);
        hold(other, "HGLG11", false);
        hold(other, "VALE3", true);
        when(provider.isEnabled()).thenReturn(true);
        when(provider.source()).thenReturn("brapi.dev");
        when(provider.quote(anyString())).thenReturn(new MarketQuoteProvider.Quote(new BigDecimal("10.5"), LocalDate.now()));
    }

    private void hold(Person p, String code, boolean deleted) {
        owner().update("INSERT INTO investment_position (id, user_id, type, subtype, code, name, balance, quantity, synced_at, deleted_at, created_at, updated_at) "
                + "VALUES (?, ?, 'EQUITY', 'STOCK', ?, 'Ativo', 21, 2, now(), CASE WHEN ? THEN now() END, now(), now())",
                java.util.UUID.randomUUID(), p.userId(), code, deleted);
    }

    @AfterEach
    void clean() {
        owner().update("DELETE FROM asset_quote");
        owner().update("DELETE FROM market_data_usage");
        cleanSeed();
    }

    @Test
    void refresh_updatesEachHeldAssetOnceADayAndTheUserSeesOnlyOwn() {
        refreshService.refresh();
        refreshService.refresh();

        assertThat(owner().queryForObject("SELECT used FROM market_data_usage WHERE counter = 'requests'", Integer.class)).isEqualTo(2);
        UserContext.runAs(person.userId(), () -> {
            var result = quoteService.quotes(person.userId());
            assertThat(result.incomplete()).isFalse();
            assertThat(result.quotes()).singleElement().satisfies(q -> {
                assertThat(q.code()).isEqualTo("PETR4");
                assertThat(q.marketValue()).isEqualTo("21.00");
            });
            assertThatThrownBy(() -> inTx(() -> jdbc.update("UPDATE asset_quote SET price = 1")))
                    .isInstanceOf(DataAccessException.class);
        });
    }

    @Test
    void reserve_stopsAtTheLimit() {
        assertThat(asSystem(() -> quoteRepository.reserve("requests", "2026-01", 2))).isEqualTo(1);
        assertThat(asSystem(() -> quoteRepository.reserve("requests", "2026-01", 2))).isEqualTo(1);
        assertThat(asSystem(() -> quoteRepository.reserve("requests", "2026-01", 2))).isZero();
        assertThat(asSystem(() -> quoteRepository.reserve("requests", "2026-02", 2))).isEqualTo(1);
    }
}
