package com.example.financas.investment.service;

import com.example.financas.investment.domain.dto.Disclaimer;
import com.example.financas.investment.domain.dto.PortfolioAnalysisDTO;
import com.example.financas.investment.domain.dto.PortfolioAnalysisDTO.Observation;
import com.example.financas.investment.domain.dto.PortfolioAnalysisDTO.Slice;
import com.example.financas.investment.domain.dto.PortfolioAnalysisDTO.Topic;
import com.example.financas.investment.domain.entity.InvestmentPosition;
import com.example.financas.investment.domain.entity.MarketIndicator;
import com.example.financas.investment.domain.enums.AssetClass;
import com.example.financas.investment.domain.enums.MaturityBucket;
import com.example.financas.investment.domain.enums.YieldType;
import com.example.financas.shared.money.BrFormat;
import com.example.financas.shared.money.MoneyUtil;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Calcula o retrato da carteira. Sem IA e sem comparar com faixa ideal: descreve, nao avalia nem sugere. */
final class PortfolioAnalyzer {

    static final int TOP = 5;

    private PortfolioAnalyzer() {
    }

    static PortfolioAnalysisDTO analyze(List<InvestmentPosition> positions, List<MarketIndicator> indicators, LocalDate today) {
        BigDecimal total = sum(positions);
        List<Slice> classes = byEnum(positions, total, PortfolioAnalyzer::assetClass, AssetClass::label);
        List<Slice> issuers = byIssuer(positions, total);
        List<Slice> top = positions.stream().sorted(Comparator.comparing(InvestmentPosition::getBalance).reversed()).limit(TOP)
                .map(p -> slice(null, p.getName(), p.getBalance(), total)).toList();
        List<Slice> maturities = byEnum(positions, total, p -> bucket(p.getDueDate(), today), MaturityBucket::label);
        List<Slice> yields = byEnum(positions.stream().filter(p -> assetClass(p) == AssetClass.FIXED_INCOME).toList(), total,
                p -> YieldType.of(p.getRateType(), p.getFixedAnnualRate() != null), YieldType::label);
        Instant updatedAt = positions.stream().map(InvestmentPosition::getSyncedAt).max(Comparator.naturalOrder()).orElse(null);
        boolean anyDueDate = positions.stream().anyMatch(p -> p.getDueDate() != null);
        return new PortfolioAnalysisDTO(MoneyUtil.scale(total), updatedAt, classes, issuers, top, maturities, yields,
                indicators.stream().map(PortfolioAnalysisDTO.Indicator::new).toList(),
                observations(classes, issuers, top, anyDueDate ? maturities : List.of(), yields), Disclaimer.TEXT);
    }

    private static List<Observation> observations(List<Slice> classes, List<Slice> issuers, List<Slice> top,
                                                  List<Slice> maturities, List<Slice> yields) {
        List<Observation> list = new ArrayList<>();
        if (!classes.isEmpty()) {
            list.add(new Observation(Topic.CLASSES, "Distribuição por classe", describe(classes),
                    "Cada classe reage de um jeito a juros, inflação e notícias. Quanto maior a parte em uma só classe, mais o "
                            + "resultado da carteira depende dela.",
                    "Você sabe o que faz cada classe da sua carteira subir ou cair?"));
        }
        if (!issuers.isEmpty()) {
            list.add(new Observation(Topic.LARGEST_ISSUER, "Maior emissor",
                    "O maior emissor representa " + percent(issuers.getFirst()) + " da carteira.",
                    "Emissor é quem responde pelo investimento. Se ele tiver problemas, essa parte da carteira é afetada.",
                    "Você conhece a situação de quem emitiu os seus maiores investimentos?"));
        }
        if (!top.isEmpty()) {
            list.add(new Observation(Topic.LARGEST_POSITION, "Maior posição",
                    "A maior posição representa " + percent(top.getFirst()) + " da carteira.",
                    "Quanto maior uma posição, mais ela pesa no resultado, para cima e para baixo.",
                    "Como você se sentiria se essa posição perdesse valor?"));
        }
        if (!maturities.isEmpty()) {
            list.add(new Observation(Topic.MATURITIES, "Vencimentos", describe(maturities),
                    "Sair de um investimento antes do vencimento pode não ser possível ou trazer perda, conforme as regras dele.",
                    "Você vai precisar de parte desse dinheiro antes do vencimento?"));
        }
        if (!yields.isEmpty()) {
            list.add(new Observation(Topic.YIELDS, "Rendimento da renda fixa", describe(yields),
                    "No prefixado, a taxa é definida no início. O que segue CDI ou Selic acompanha os juros. O que segue a inflação "
                            + "acompanha um índice de preços.",
                    "Você sabe de onde vem o rendimento de cada parte da sua renda fixa?"));
        }
        return list;
    }

    private static String describe(List<Slice> slices) {
        return slices.stream().map(s -> s.label() + ": " + percent(s)).collect(Collectors.joining("; ")) + ".";
    }

    private static String percent(Slice slice) {
        return BrFormat.number(slice.percent()) + "%";
    }

    static AssetClass assetClass(InvestmentPosition p) {
        return AssetClassMapper.map(p.getType(), p.getSubtype());
    }

    private static MaturityBucket bucket(LocalDate dueDate, LocalDate today) {
        if (dueDate == null) {
            return MaturityBucket.NOT_INFORMED;
        }
        if (dueDate.isBefore(today)) {
            return MaturityBucket.PAST_DUE;
        }
        if (!dueDate.isAfter(today.plusDays(30))) {
            return MaturityBucket.UP_TO_30_DAYS;
        }
        return dueDate.isAfter(today.plusYears(1)) ? MaturityBucket.OVER_1_YEAR : MaturityBucket.UP_TO_1_YEAR;
    }

    /** Na ordem do enum; grupos sem posicao ficam de fora. */
    private static <E extends Enum<E>> List<Slice> byEnum(List<InvestmentPosition> positions, BigDecimal total,
                                                          Function<InvestmentPosition, E> key, Function<E, String> label) {
        Map<E, List<InvestmentPosition>> groups = positions.stream().collect(Collectors.groupingBy(key));
        return groups.entrySet().stream().sorted(Map.Entry.comparingByKey())
                .map(e -> slice(e.getKey().name(), label.apply(e.getKey()), sum(e.getValue()), total)).toList();
    }

    /** O mesmo emissor pode vir com caixa e espacos diferentes. */
    private static List<Slice> byIssuer(List<InvestmentPosition> positions, BigDecimal total) {
        Map<String, List<InvestmentPosition>> groups = new HashMap<>();
        positions.stream().filter(p -> p.getIssuer() != null && !p.getIssuer().isBlank())
                .forEach(p -> groups.computeIfAbsent(p.getIssuer().trim().replaceAll("\\s+", " ").toUpperCase(Locale.ROOT),
                        k -> new ArrayList<>()).add(p));
        return groups.values().stream().map(g -> slice(null, g.getFirst().getIssuer().trim(), sum(g), total))
                .sorted(Comparator.comparing(Slice::amount).reversed().thenComparing(Slice::label)).limit(TOP).toList();
    }

    static BigDecimal sum(List<InvestmentPosition> positions) {
        return positions.stream().map(InvestmentPosition::getBalance).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static Slice slice(String code, String label, BigDecimal amount, BigDecimal total) {
        return new Slice(code, label, MoneyUtil.scale(amount), InvestmentService.percent(amount, total));
    }
}
