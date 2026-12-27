package com.example.financas.investment;

import com.example.financas.config.db.UserContext;
import com.example.financas.investment.client.EconomicIndicatorProvider;
import com.example.financas.investment.domain.dto.InvestorAnswersDTO;
import com.example.financas.investment.domain.dto.InvestorAnswersDTO.Capacity;
import com.example.financas.investment.domain.dto.InvestorAnswersDTO.Experience;
import com.example.financas.investment.domain.dto.InvestorAnswersDTO.Horizon;
import com.example.financas.investment.domain.dto.InvestorAnswersDTO.LossReaction;
import com.example.financas.investment.domain.dto.InvestorAnswersDTO.Objective;
import com.example.financas.investment.service.InvestmentUserDataEraser;
import com.example.financas.investment.service.InvestorProfileService;
import com.example.financas.investment.service.PortfolioAnalysisService;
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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/** Perfil, indicadores e analise em PostgreSQL real com RLS: isolamento, soft delete, purga e tabelas aposentadas. */
class InvestorProfileIT extends PluggyPostgresBase {

    private static final InvestorAnswersDTO ANSWERS = new InvestorAnswersDTO(Objective.INCOME, Horizon.MEDIUM,
            LossReaction.HOLD, Experience.SOME, Capacity.LOW, true);

    @MockitoBean
    private EconomicIndicatorProvider indicatorProvider;
    @Autowired
    private InvestorProfileService profileService;
    @Autowired
    private PortfolioAnalysisService analysisService;
    @Autowired
    private InvestmentUserDataEraser eraser;
    @Autowired
    private JdbcTemplate jdbc;

    private Person a;
    private Person b;

    @BeforeEach
    void seed() {
        a = seedPerson();
        b = seedPerson();
        when(indicatorProvider.latest(any())).thenReturn(
                new EconomicIndicatorProvider.Observation(new BigDecimal("0.55"), LocalDate.of(2026, 1, 1)));
    }

    @AfterEach
    void clean() {
        owner().update("DELETE FROM investor_profile");
        owner().update("DELETE FROM market_indicator");
        cleanSeed();
    }

    private int count(String where) {
        return owner().queryForObject("SELECT count(*) FROM investor_profile WHERE " + where, Integer.class);
    }

    @Test
    void save_twice_softDeletesThePreviousAndIsIsolatedByRls() {
        UserContext.runAs(a.userId(), () -> {
            profileService.save(a.userId(), ANSWERS);
            profileService.save(a.userId(), ANSWERS);
        });

        assertThat(count("deleted_at IS NULL")).isEqualTo(1);
        assertThat(count("deleted_at IS NOT NULL")).isEqualTo(1);
        UserContext.runAs(b.userId(), () -> assertThat(
                inTx(() -> jdbc.queryForObject("SELECT count(*) FROM investor_profile", Integer.class))).isZero());
    }

    @Test
    void erase_keepsAnonymousProfile() {
        UserContext.runAs(a.userId(), () -> {
            profileService.save(a.userId(), ANSWERS);
        });

        asSystem(() -> {
            eraser.erase(a.userId());
            return null;
        });

        assertThat(count("user_id IS NULL AND objective IS NULL AND emergency_reserve IS NULL AND profile = 'MODERATE' "
                + "AND deleted_at IS NOT NULL")).isEqualTo(1);
    }

    @Test
    void analyze_seesOnlyOwnPositionsAndStoresIndicators() {
        owner().update("INSERT INTO investment_position (id, user_id, type, subtype, name, balance, synced_at, created_at, updated_at) "
                + "VALUES (?, ?, 'FIXED_INCOME', 'CDB', 'CDB', 100, now(), now(), now())", java.util.UUID.randomUUID(), a.userId());

        UserContext.runAs(a.userId(), () -> {
            var analysis = analysisService.analyze(a.userId());
            assertThat(analysis.total()).isEqualTo("100.00");
            assertThat(analysis.indicators()).hasSize(3);
        });
        UserContext.runAs(b.userId(), () -> assertThat(analysisService.analyze(b.userId()).total()).isEqualTo("0.00"));
    }

    @Test
    void retiredRecommendationTables_areOutOfReachForTheApplication() {
        UserContext.runAs(a.userId(), () -> assertThatThrownBy(() -> inTx(() ->
                jdbc.queryForObject("SELECT count(*) FROM investment_recommendation", Integer.class)))
                .isInstanceOf(DataAccessException.class));
        UserContext.runAs(a.userId(), () -> assertThatThrownBy(() -> inTx(() ->
                jdbc.update("UPDATE market_indicator SET series = 1"))).isInstanceOf(DataAccessException.class));
    }
}
