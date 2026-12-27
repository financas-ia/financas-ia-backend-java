package com.example.financas.investment.config;

import com.example.financas.investment.domain.enums.AssetClass;
import com.example.financas.investment.domain.enums.RiskProfile;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.math.BigDecimal;
import java.util.EnumMap;
import java.util.Map;

/**
 * Faixa de cada classe por perfil, em percentual ({@code investment.allocation.bands.<perfil>.<classe>.min|max}). O que nao
 * for informado usa o padrao abaixo. Parametros de teste, sem validacao de especialista.
 */
@ConfigurationProperties("investment.allocation")
public record AllocationProperties(Map<RiskProfile, Map<AssetClass, Band>> bands) {

    public record Band(BigDecimal min, BigDecimal max) {
        public Band {
            if (min == null || max == null || min.signum() < 0 || min.compareTo(max) > 0
                    || max.compareTo(BigDecimal.valueOf(100)) > 0) {
                throw new IllegalArgumentException("Faixa de alocacao invalida: use 0 <= min <= max <= 100");
            }
        }

        static Band of(int min, int max) {
            return new Band(BigDecimal.valueOf(min), BigDecimal.valueOf(max));
        }
    }

    public AllocationProperties {
        Map<RiskProfile, Map<AssetClass, Band>> merged = new EnumMap<>(RiskProfile.class);
        merged.put(RiskProfile.CONSERVATIVE, defaults(Band.of(80, 100), Band.of(0, 10), Band.of(0, 10)));
        merged.put(RiskProfile.MODERATE, defaults(Band.of(50, 80), Band.of(10, 30), Band.of(5, 20)));
        merged.put(RiskProfile.AGGRESSIVE, defaults(Band.of(20, 50), Band.of(30, 60), Band.of(10, 30)));
        if (bands != null) {
            bands.forEach((profile, classes) -> merged.get(profile).putAll(classes));
        }
        bands = merged;
    }

    private static Map<AssetClass, Band> defaults(Band fixedIncome, Band equities, Band realEstate) {
        return new EnumMap<>(Map.of(AssetClass.FIXED_INCOME, fixedIncome, AssetClass.EQUITIES, equities,
                AssetClass.REAL_ESTATE_FUNDS, realEstate));
    }
}
