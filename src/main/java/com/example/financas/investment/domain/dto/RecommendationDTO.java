package com.example.financas.investment.domain.dto;

import com.example.financas.investment.domain.entity.InvestmentRecommendation;
import com.example.financas.investment.domain.entity.InvestmentRecommendationItem;
import com.example.financas.investment.domain.enums.AllocationStatus;
import com.example.financas.investment.domain.enums.AssetClass;
import com.example.financas.investment.domain.enums.AssetsStatus;
import com.example.financas.investment.domain.enums.RecommendationItemKind;
import com.example.financas.investment.domain.enums.RiskProfile;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;

/** {@code balanced=true}: a carteira esta dentro das faixas do perfil e nenhuma classe foi indicada. */
public record RecommendationDTO(UUID id, Instant createdAt, RiskProfile profile, boolean balanced, String disclaimer,
                                List<Indicator> indicators, List<ClassItem> classes, List<Asset> assets,
                                AssetsStatus assetsStatus) {

    public record Indicator(String code, String label, BigDecimal value, LocalDate referenceDate, String source) {
        Indicator(InvestmentRecommendationItem i) {
            this(i.getCode(), i.getLabel(), i.getAmount(), i.getReferenceDate(), i.getSource());
        }
    }

    /** {@code rationale} e {@code risks} so vem nas classes com {@code recommended=true}. */
    public record ClassItem(AssetClass assetClass, String label, boolean recommended, AllocationStatus status,
                            BigDecimal currentPercent, BigDecimal minPercent, BigDecimal maxPercent,
                            String rationale, String risks) {
        ClassItem(InvestmentRecommendationItem i) {
            this(i.getAssetClass(), i.getLabel(), i.isRecommended(), i.getAllocationStatus(), i.getCurrentPercent(),
                    i.getMinPercent(), i.getMaxPercent(), i.getRationale(), i.getRisks());
        }
    }

    public record Asset(String code, String name, AssetClass assetClass, BigDecimal price, LocalDate quotedAt, String source,
                        String rationale, String risks) {
        Asset(InvestmentRecommendationItem i) {
            this(i.getCode(), i.getLabel(), i.getAssetClass(), i.getAmount(), i.getReferenceDate(), i.getSource(),
                    i.getRationale(), i.getRisks());
        }
    }

    public RecommendationDTO(InvestmentRecommendation r, List<InvestmentRecommendationItem> items) {
        this(r.getId(), r.getCreatedAt(), r.getProfile(), r.isBalanced(), Disclaimer.text(r.getDisclaimerVersion()),
                of(items, RecommendationItemKind.INDICATOR, Indicator::new), of(items, RecommendationItemKind.CLASS, ClassItem::new),
                of(items, RecommendationItemKind.ASSET, Asset::new), r.getAssetsStatus());
    }

    private static <T> List<T> of(List<InvestmentRecommendationItem> items, RecommendationItemKind kind,
                                  Function<InvestmentRecommendationItem, T> mapper) {
        return items.stream().filter(i -> i.getKind() == kind).map(mapper).toList();
    }
}
