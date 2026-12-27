package com.example.financas.investment;

import com.example.financas.config.db.UserContext;
import com.example.financas.ia.service.InvestmentRecommendationService;
import com.example.financas.ia.service.RecommendationWriter;
import com.example.financas.ia.ratelimit.AiRateLimiter;
import com.example.financas.investment.client.EconomicIndicatorProvider;
import com.example.financas.investment.domain.dto.InvestorAnswersDTO;
import com.example.financas.investment.domain.dto.InvestorAnswersDTO.Capacity;
import com.example.financas.investment.domain.dto.InvestorAnswersDTO.Experience;
import com.example.financas.investment.domain.dto.InvestorAnswersDTO.Horizon;
import com.example.financas.investment.domain.dto.InvestorAnswersDTO.LossReaction;
import com.example.financas.investment.domain.dto.InvestorAnswersDTO.Objective;
import com.example.financas.investment.domain.dto.RecommendationDTO;
import com.example.financas.investment.service.InvestmentUserDataEraser;
import com.example.financas.investment.service.InvestorProfileService;
import com.example.financas.pluggy.PluggyPostgresBase;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/** Perfil, indicadores e recomendacao em PostgreSQL real com RLS: gravacao, isolamento, registro nao editavel e purga. */
@TestPropertySource(properties = "financas.ai.investment.recommendation.enabled=true")
class InvestmentRecommendationIT extends PluggyPostgresBase {

    private static final InvestorAnswersDTO MODERATE = new InvestorAnswersDTO(Objective.INCOME, Horizon.MEDIUM,
            LossReaction.HOLD, Experience.SOME, Capacity.LOW, true);

    @MockitoBean
    private RecommendationWriter writer;
    @MockitoBean
    private AiRateLimiter rateLimiter;
    @MockitoBean
    private EconomicIndicatorProvider indicatorProvider;
    @Autowired
    private InvestorProfileService profileService;
    @Autowired
    private InvestmentRecommendationService recommendationService;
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
        when(writer.write(any(), any())).thenReturn(new RecommendationWriter.Result("gemini-teste",
                Map.of(0, new RecommendationWriter.Text("Diversifica.", "Oscila."))));
        when(indicatorProvider.latest(any())).thenReturn(
                new EconomicIndicatorProvider.Observation(new BigDecimal("0.55"), LocalDate.of(2026, 1, 1)));
    }

    @AfterEach
    void clean() {
        owner().update("DELETE FROM investment_recommendation_item");
        owner().update("DELETE FROM investment_recommendation");
        owner().update("DELETE FROM investor_profile");
        owner().update("DELETE FROM market_indicator");
        cleanSeed();
    }

    private RecommendationDTO recommend(Person p) {
        AtomicReference<RecommendationDTO> result = new AtomicReference<>();
        UserContext.runAs(p.userId(), () -> {
            profileService.save(p.userId(), MODERATE);
            result.set(recommendationService.recommend(p.userId()));
        });
        return result.get();
    }

    private long listed(Person p) {
        AtomicReference<Long> total = new AtomicReference<>();
        UserContext.runAs(p.userId(), () -> total.set(recommendationService.list(p.userId(), PageRequest.of(0, 10)).getTotalElements()));
        return total.get();
    }

    private int count(String table, String where) {
        return owner().queryForObject("SELECT count(*) FROM " + table + " WHERE " + where, Integer.class);
    }

    @Test
    void recommend_savesEverythingAndOnlyTheOwnerSeesIt() {
        RecommendationDTO created = recommend(a);

        assertThat(created.id()).isNotNull();
        assertThat(created.createdAt()).isNotNull();
        assertThat(created.indicators()).hasSize(3);
        assertThat(count("investment_recommendation_item", "recommendation_id = '" + created.id() + "'"))
                .isGreaterThanOrEqualTo(6);
        assertThat(listed(a)).isEqualTo(1);
        assertThat(listed(b)).isZero();
        UserContext.runAs(b.userId(), () -> {
            for (String table : new String[]{"investor_profile", "investment_recommendation", "investment_recommendation_item"}) {
                assertThat(inTx(() -> jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class))).as(table).isZero();
            }
        });
    }

    @Test
    void record_updateByTheApplicationRole_isDenied() {
        recommend(a);

        UserContext.runAs(a.userId(), () -> assertThatThrownBy(() -> inTx(() ->
                jdbc.update("UPDATE investment_recommendation SET profile = 'AGGRESSIVE'"))).isInstanceOf(DataAccessException.class));
        UserContext.runAs(a.userId(), () -> assertThatThrownBy(() -> inTx(() ->
                jdbc.update("UPDATE market_indicator SET series = 1"))).isInstanceOf(DataAccessException.class));
    }

    @Test
    void profile_answeredAgain_softDeletesThePrevious() {
        UserContext.runAs(a.userId(), () -> {
            profileService.save(a.userId(), MODERATE);
            profileService.save(a.userId(), MODERATE);
        });

        assertThat(count("investor_profile", "deleted_at IS NULL")).isEqualTo(1);
        assertThat(count("investor_profile", "deleted_at IS NOT NULL")).isEqualTo(1);
    }

    @Test
    void erase_keepsAnonymousRecords() {
        UUID id = recommend(a).id();
        recommend(b);

        asSystem(() -> {
            eraser.erase(a.userId());
            return null;
        });

        assertThat(count("investor_profile", "user_id IS NULL AND objective IS NULL AND emergency_reserve IS NULL "
                + "AND profile = 'MODERATE' AND deleted_at IS NOT NULL")).isEqualTo(1);
        assertThat(count("investment_recommendation", "id = '" + id + "' AND user_id IS NULL AND deleted_at IS NOT NULL")).isEqualTo(1);
        assertThat(count("investment_recommendation_item", "recommendation_id = '" + id + "' AND (user_id IS NOT NULL OR deleted_at IS NULL)"))
                .isZero();
        assertThat(listed(b)).isEqualTo(1);
    }
}
