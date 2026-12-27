package com.example.financas.investment.service;

import com.example.financas.investment.config.AllocationProperties;
import com.example.financas.investment.domain.dto.ClassAllocation;
import com.example.financas.investment.domain.entity.InvestmentPosition;
import com.example.financas.investment.domain.enums.AllocationStatus;
import com.example.financas.investment.domain.enums.AssetClass;
import com.example.financas.investment.domain.enums.RiskProfile;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Compara a carteira com a faixa do perfil, sem IA: a mesma entrada da sempre a mesma saida. Carteira vazia fica com 0% em
 * tudo, entao o resultado depende so do perfil.
 */
@Component
public class AllocationAdvisor {

    private final AllocationProperties properties;

    public AllocationAdvisor(AllocationProperties properties) {
        this.properties = properties;
    }

    /** As tres classes com faixa, sempre na mesma ordem. So as {@code BELOW} sao indicadas. */
    public List<ClassAllocation> evaluate(RiskProfile profile, List<InvestmentPosition> positions) {
        Map<AssetClass, BigDecimal> amounts = new EnumMap<>(AssetClass.class);
        BigDecimal total = BigDecimal.ZERO;
        for (InvestmentPosition p : positions) {
            amounts.merge(AssetClassMapper.map(p.getType(), p.getSubtype()), p.getBalance(), BigDecimal::add);
            total = total.add(p.getBalance());
        }
        BigDecimal portfolioTotal = total;
        return Stream.of(AssetClass.FIXED_INCOME, AssetClass.EQUITIES, AssetClass.REAL_ESTATE_FUNDS).map(assetClass -> {
            BigDecimal percent = InvestmentService.percent(amounts.getOrDefault(assetClass, BigDecimal.ZERO), portfolioTotal);
            AllocationProperties.Band band = properties.bands().get(profile).get(assetClass);
            return new ClassAllocation(assetClass, percent, band.min(), band.max(), status(percent, band));
        }).toList();
    }

    private static AllocationStatus status(BigDecimal percent, AllocationProperties.Band band) {
        if (percent.compareTo(band.min()) < 0) {
            return AllocationStatus.BELOW;
        }
        return percent.compareTo(band.max()) > 0 ? AllocationStatus.ABOVE : AllocationStatus.WITHIN;
    }
}
