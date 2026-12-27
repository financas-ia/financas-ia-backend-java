package com.example.financas.investment;

import com.example.financas.config.db.UserContext;
import com.example.financas.investment.client.MarketQuoteProvider;
import com.example.financas.investment.domain.enums.AssetClass;
import com.example.financas.investment.domain.enums.AssetsStatus;
import com.example.financas.investment.domain.enums.RiskProfile;
import com.example.financas.investment.repository.AssetQuoteRepository;
import com.example.financas.investment.service.AssetCandidateSelector;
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
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/** Lista de ativos, cotacoes e contador em PostgreSQL real: a aplicacao le, so o sistema grava. */
class QuoteRefreshIT extends PluggyPostgresBase {

    @MockitoBean
    private MarketQuoteProvider provider;
    @Autowired
    private QuoteRefreshService refreshService;
    @Autowired
    private AssetCandidateSelector selector;
    @Autowired
    private AssetQuoteRepository quoteRepository;
    @Autowired
    private JdbcTemplate jdbc;

    private Person person;

    @BeforeEach
    void seed() {
        person = seedPerson();
        when(provider.isEnabled()).thenReturn(true);
        when(provider.source()).thenReturn("brapi.dev");
        when(provider.quote(anyString())).thenReturn(new MarketQuoteProvider.Quote(new BigDecimal("10.5"), LocalDate.now()));
    }

    @AfterEach
    void clean() {
        owner().update("DELETE FROM asset_quote");
        owner().update("DELETE FROM market_data_usage");
        cleanSeed();
    }

    @Test
    void refresh_updatesTheTwentyAssetsOnceADayAndTheUserCanReadThem() {
        refreshService.refresh();
        refreshService.refresh();

        assertThat(owner().queryForObject("SELECT used FROM market_data_usage WHERE counter = 'requests'", Integer.class)).isEqualTo(20);
        UserContext.runAs(person.userId(), () -> {
            var selection = selector.select(RiskProfile.MODERATE, List.of(AssetClass.REAL_ESTATE_FUNDS));
            assertThat(selection.status()).isEqualTo(AssetsStatus.AVAILABLE);
            assertThat(selection.candidates()).hasSize(6);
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
