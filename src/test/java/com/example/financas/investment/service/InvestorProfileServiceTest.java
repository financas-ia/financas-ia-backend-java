package com.example.financas.investment.service;

import com.example.financas.investment.domain.dto.InvestorAnswersDTO;
import com.example.financas.investment.domain.dto.InvestorAnswersDTO.Capacity;
import com.example.financas.investment.domain.dto.InvestorAnswersDTO.Experience;
import com.example.financas.investment.domain.dto.InvestorAnswersDTO.Horizon;
import com.example.financas.investment.domain.dto.InvestorAnswersDTO.LossReaction;
import com.example.financas.investment.domain.dto.InvestorAnswersDTO.Objective;
import com.example.financas.investment.domain.enums.RiskProfile;
import com.example.financas.investment.repository.InvestorProfileRepository;
import com.example.financas.shared.exception.NotFoundException;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class InvestorProfileServiceTest {

    private static final Instant NOW = Instant.parse("2026-03-10T12:00:00Z");

    private final InvestorProfileRepository repository = mock(InvestorProfileRepository.class);
    private final InvestorProfileService service = new InvestorProfileService(repository, Clock.fixed(NOW, ZoneOffset.UTC));
    private final UUID user = UUID.randomUUID();

    private static InvestorAnswersDTO answers(Horizon horizon, LossReaction loss, Experience experience, boolean reserve) {
        return new InvestorAnswersDTO(Objective.INCOME, horizon, loss, experience, Capacity.LOW, reserve);
    }

    @Test
    void calculate_scoreBoundaries_followTheRule() {
        assertThat(InvestorProfileService.calculate(answers(Horizon.MEDIUM, LossReaction.HOLD, Experience.NONE, true)))
                .as("3 pontos").isEqualTo(RiskProfile.CONSERVATIVE);
        assertThat(InvestorProfileService.calculate(answers(Horizon.MEDIUM, LossReaction.HOLD, Experience.SOME, true)))
                .as("4 pontos").isEqualTo(RiskProfile.MODERATE);
        assertThat(InvestorProfileService.calculate(answers(Horizon.LONG, LossReaction.BUY_MORE, Experience.SOME, true)))
                .as("6 pontos").isEqualTo(RiskProfile.MODERATE);
        assertThat(InvestorProfileService.calculate(answers(Horizon.LONG, LossReaction.BUY_MORE, Experience.EXPERIENCED, true)))
                .as("7 pontos").isEqualTo(RiskProfile.AGGRESSIVE);
    }

    @Test
    void calculate_noReserveOrShortHorizon_isLimitedToConservative() {
        assertThat(InvestorProfileService.calculate(answers(Horizon.LONG, LossReaction.BUY_MORE, Experience.EXPERIENCED, false)))
                .isEqualTo(RiskProfile.CONSERVATIVE);
        assertThat(InvestorProfileService.calculate(answers(Horizon.SHORT, LossReaction.BUY_MORE, Experience.EXPERIENCED, true)))
                .isEqualTo(RiskProfile.CONSERVATIVE);
    }

    @Test
    void save_newAnswers_softDeletesThePreviousFirstAndIsValidFor12Months() {
        when(repository.saveAndFlush(any())).thenAnswer(i -> i.getArgument(0));

        var saved = service.save(user, answers(Horizon.MEDIUM, LossReaction.HOLD, Experience.SOME, true));

        assertThat(saved.profile()).isEqualTo(RiskProfile.MODERATE);
        assertThat(saved.validUntil()).isEqualTo(LocalDate.of(2027, 3, 10));
        assertThat(saved.expired()).isFalse();
        var order = inOrder(repository);
        order.verify(repository).softDeleteActive(user, NOW);
        order.verify(repository).saveAndFlush(any());
    }

    @Test
    void get_notAnswered_throwsNotFound() {
        when(repository.findByUserIdAndDeletedAtIsNull(user)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.get(user)).isInstanceOf(NotFoundException.class);
    }
}
