package com.example.financas.investment.service;

import com.example.financas.investment.domain.dto.Disclaimer;
import com.example.financas.investment.domain.dto.SimulationDTO;
import com.example.financas.investment.domain.dto.SimulationRequestDTO;
import com.example.financas.investment.domain.entity.InvestmentPosition;
import com.example.financas.investment.domain.enums.AssetClass;
import com.example.financas.investment.repository.InvestmentPositionRepository;
import com.example.financas.shared.exception.dto.BadRequestException;
import com.example.financas.shared.money.MoneyUtil;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Mostra como a carteira ficaria com os percentuais que a pessoa escolheu. So conta: nao grava, nao usa IA e nao sugere valores. */
@Service
public class PortfolioSimulationService {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private final InvestmentPositionRepository positionRepository;

    public PortfolioSimulationService(InvestmentPositionRepository positionRepository) {
        this.positionRepository = positionRepository;
    }

    @Transactional(readOnly = true)
    public SimulationDTO simulate(UUID userId, SimulationRequestDTO request) {
        Map<AssetClass, BigDecimal> targets = targets(request);
        List<InvestmentPosition> positions = positionRepository.findByUserIdAndDeletedAtIsNullOrderByBalanceDescIdAsc(userId);
        BigDecimal currentTotal = MoneyUtil.scale(PortfolioAnalyzer.sum(positions));
        BigDecimal simulatedTotal = request.totalAmount() == null ? currentTotal : MoneyUtil.scale(request.totalAmount());
        if (simulatedTotal.signum() <= 0) {
            throw new BadRequestException("A carteira está vazia; informe um valor total para simular");
        }

        Map<AssetClass, BigDecimal> current = new EnumMap<>(AssetClass.class);
        positions.forEach(p -> current.merge(PortfolioAnalyzer.assetClass(p), p.getBalance(), BigDecimal::add));
        Map<AssetClass, BigDecimal> simulated = distribute(targets, simulatedTotal);

        List<SimulationDTO.ClassSimulation> classes = Arrays.stream(AssetClass.values())
                .filter(c -> current.containsKey(c) || targets.containsKey(c)).map(c -> {
                    BigDecimal before = MoneyUtil.scale(current.get(c));
                    BigDecimal after = MoneyUtil.scale(simulated.get(c));
                    return new SimulationDTO.ClassSimulation(c, c.label(), before, InvestmentService.percent(before, currentTotal),
                            after, MoneyUtil.scale(targets.get(c)), after.subtract(before));
                }).toList();
        return new SimulationDTO(currentTotal, simulatedTotal, classes, Disclaimer.TEXT);
    }

    private static Map<AssetClass, BigDecimal> targets(SimulationRequestDTO request) {
        Map<AssetClass, BigDecimal> targets = new EnumMap<>(AssetClass.class);
        for (SimulationRequestDTO.Target target : request.targets()) {
            if (targets.put(target.assetClass(), target.percent()) != null) {
                throw new BadRequestException("Cada classe só pode aparecer uma vez");
            }
        }
        BigDecimal sum = targets.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        if (sum.compareTo(HUNDRED) != 0) {
            throw new BadRequestException("Os percentuais devem somar 100");
        }
        return targets;
    }

    /** A sobra de centavos do arredondamento vai para a maior classe, para a soma fechar com o total. */
    private static Map<AssetClass, BigDecimal> distribute(Map<AssetClass, BigDecimal> targets, BigDecimal total) {
        Map<AssetClass, BigDecimal> amounts = new EnumMap<>(AssetClass.class);
        targets.forEach((c, percent) -> amounts.put(c, MoneyUtil.divide(total.multiply(percent), HUNDRED)));
        BigDecimal rest = total.subtract(amounts.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add));
        AssetClass largest = targets.entrySet().stream().max(Map.Entry.comparingByValue()).orElseThrow().getKey();
        amounts.merge(largest, rest, BigDecimal::add);
        return amounts;
    }
}
