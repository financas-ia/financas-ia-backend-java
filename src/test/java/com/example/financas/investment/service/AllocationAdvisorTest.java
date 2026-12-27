package com.example.financas.investment.service;

import com.example.financas.investment.config.AllocationProperties;
import com.example.financas.investment.domain.dto.ClassAllocation;
import com.example.financas.investment.domain.entity.InvestmentPosition;
import com.example.financas.investment.domain.enums.AllocationStatus;
import com.example.financas.investment.domain.enums.AssetClass;
import com.example.financas.investment.domain.enums.RiskProfile;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AllocationAdvisorTest {

    private final AllocationAdvisor advisor = new AllocationAdvisor(new AllocationProperties(null));

    private static InvestmentPosition position(String type, String subtype, String balance) {
        InvestmentPosition p = new InvestmentPosition();
        p.setType(type);
        p.setSubtype(subtype);
        p.setBalance(new BigDecimal(balance));
        return p;
    }

    private List<AssetClass> indicated(RiskProfile profile, InvestmentPosition... positions) {
        return advisor.evaluate(profile, List.of(positions)).stream()
                .filter(a -> a.status() == AllocationStatus.BELOW).map(ClassAllocation::assetClass).toList();
    }

    @Test
    void evaluate_moderateAllInFixedIncome_indicatesEquitiesAndRealEstate() {
        assertThat(indicated(RiskProfile.MODERATE, position("FIXED_INCOME", "CDB", "1000")))
                .containsExactly(AssetClass.EQUITIES, AssetClass.REAL_ESTATE_FUNDS);
    }

    @Test
    void evaluate_balancedPortfolio_indicatesNothing() {
        assertThat(indicated(RiskProfile.MODERATE, position("FIXED_INCOME", "TREASURY", "70"),
                position("EQUITY", "STOCK", "10"), position("ETF", "ETF", "10"),
                position("EQUITY", "REAL_ESTATE_FUND", "10"))).isEmpty();
    }

    @Test
    void evaluate_emptyPortfolio_usesOnlyTheProfile() {
        assertThat(indicated(RiskProfile.CONSERVATIVE)).containsExactly(AssetClass.FIXED_INCOME);
        assertThat(indicated(RiskProfile.AGGRESSIVE)).hasSize(3);
    }

    @Test
    void evaluate_otherInvestments_countInTheTotal() {
        var allocations = advisor.evaluate(RiskProfile.MODERATE, List.of(position("FIXED_INCOME", "CDB", "50"),
                position("COE", "STRUCTURED_OPERATIONS_CERTIFICATE", "50")));

        assertThat(allocations.getFirst().currentPercent()).isEqualTo("50.00");
        assertThat(allocations.getFirst().status()).as("limite inclusivo").isEqualTo(AllocationStatus.WITHIN);
        assertThat(allocations).extracting(ClassAllocation::assetClass).doesNotContain(AssetClass.OTHER);
    }

    @Test
    void map_unknownSubtype_isOther() {
        assertThat(AssetClassMapper.map("EQUITY", "ALGO_NOVO")).isEqualTo(AssetClass.OTHER);
        assertThat(AssetClassMapper.map(null, null)).isEqualTo(AssetClass.OTHER);
        assertThat(AssetClassMapper.map("ETF", null)).isEqualTo(AssetClass.EQUITIES);
    }

    @Test
    void properties_partialOverride_keepsTheOtherDefaults() {
        var properties = new AllocationProperties(Map.of(RiskProfile.MODERATE, Map.of(AssetClass.EQUITIES,
                new AllocationProperties.Band(BigDecimal.ONE, BigDecimal.TEN))));

        assertThat(properties.bands().get(RiskProfile.MODERATE).get(AssetClass.EQUITIES).max()).isEqualByComparingTo("10");
        assertThat(properties.bands().get(RiskProfile.MODERATE).get(AssetClass.FIXED_INCOME).min()).isEqualByComparingTo("50");
        assertThatThrownBy(() -> new AllocationProperties.Band(BigDecimal.TEN, BigDecimal.ONE))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
