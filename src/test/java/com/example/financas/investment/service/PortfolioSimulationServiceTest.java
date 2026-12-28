package com.example.financas.investment.service;

import com.example.financas.investment.domain.dto.SimulationDTO;
import com.example.financas.investment.domain.dto.SimulationDTO.ClassSimulation;
import com.example.financas.investment.domain.dto.SimulationRequestDTO;
import com.example.financas.investment.domain.dto.SimulationRequestDTO.Target;
import com.example.financas.investment.domain.entity.InvestmentPosition;
import com.example.financas.investment.domain.enums.AssetClass;
import com.example.financas.investment.repository.InvestmentPositionRepository;
import com.example.financas.shared.exception.dto.BadRequestException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PortfolioSimulationServiceTest {

    private final InvestmentPositionRepository repository = mock(InvestmentPositionRepository.class);
    private final PortfolioSimulationService service = new PortfolioSimulationService(repository);
    private final UUID user = UUID.randomUUID();

    private void portfolio(String fixedIncome) {
        InvestmentPosition p = new InvestmentPosition();
        p.setType("FIXED_INCOME");
        p.setBalance(new BigDecimal(fixedIncome));
        when(repository.findByUserIdAndDeletedAtIsNullOrderByBalanceDescIdAsc(user)).thenReturn(List.of(p));
    }

    private static Target target(AssetClass assetClass, String percent) {
        return new Target(assetClass, new BigDecimal(percent));
    }

    private SimulationDTO simulate(String total, Target... targets) {
        return service.simulate(user, new SimulationRequestDTO(List.of(targets), total == null ? null : new BigDecimal(total)));
    }

    @Test
    void simulate_ownPortfolio_comparesCurrentAndSimulated() {
        portfolio("1000.00");

        var result = simulate(null, target(AssetClass.FIXED_INCOME, "60"), target(AssetClass.EQUITIES, "40"));

        assertThat(result.classes()).extracting(c -> c.assetClass() + ":" + c.currentAmount() + ":" + c.simulatedAmount() + ":" + c.difference())
                .containsExactly("FIXED_INCOME:1000.00:600.00:-400.00", "EQUITIES:0.00:400.00:400.00");
    }

    @Test
    void simulate_classOwnedButOmitted_goesToZero() {
        portfolio("1000.00");

        assertThat(simulate(null, target(AssetClass.EQUITIES, "100")).classes().getFirst())
                .satisfies(c -> assertThat(c.simulatedAmount()).isEqualTo("0.00"));
    }

    @Test
    void simulate_rounding_sumsExactlyTheTotal() {
        var result = simulate("0.05", target(AssetClass.FIXED_INCOME, "33.34"), target(AssetClass.EQUITIES, "33.33"),
                target(AssetClass.REAL_ESTATE_FUNDS, "33.33"));

        assertThat(result.classes().stream().map(ClassSimulation::simulatedAmount).reduce(BigDecimal.ZERO, BigDecimal::add))
                .isEqualByComparingTo("0.05");
    }

    @Test
    void simulate_invalidInput_isRejected() {
        portfolio("1000.00");
        assertThatThrownBy(() -> simulate(null, target(AssetClass.EQUITIES, "99.99"))).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> simulate(null, target(AssetClass.EQUITIES, "50"), target(AssetClass.EQUITIES, "50")))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void simulate_emptyPortfolioWithoutAmount_isRejected() {
        assertThatThrownBy(() -> simulate(null, target(AssetClass.EQUITIES, "100"))).isInstanceOf(BadRequestException.class);
    }
}
