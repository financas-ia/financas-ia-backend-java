package com.example.financas.investment.service;

import com.example.financas.investment.domain.dto.InvestmentPositionDTO;
import com.example.financas.investment.domain.dto.InvestmentSummaryDTO;
import com.example.financas.investment.domain.entity.InvestmentPosition;
import com.example.financas.investment.repository.InvestmentPositionRepository;
import com.example.financas.shared.money.MoneyUtil;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/** Leitura da carteira do proprio usuario (inclusive para ADMIN). */
@Service
public class InvestmentService {

    private static final Sort ORDER = Sort.by(Sort.Order.desc("balance"), Sort.Order.asc("id"));
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private final InvestmentPositionRepository positionRepository;

    public InvestmentService(InvestmentPositionRepository positionRepository) {
        this.positionRepository = positionRepository;
    }

    /** Ordem fixa (maior saldo primeiro): a ordenacao pedida pelo cliente e ignorada. */
    @Transactional(readOnly = true)
    public Page<InvestmentPositionDTO> list(UUID userId, Pageable pageable) {
        Pageable ordered = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), ORDER);
        return positionRepository.findByUserIdAndDeletedAtIsNull(userId, ordered).map(InvestmentPositionDTO::new);
    }

    @Transactional(readOnly = true)
    public InvestmentSummaryDTO summary(UUID userId) {
        List<InvestmentPosition> positions = positionRepository.findByUserIdAndDeletedAtIsNullOrderByBalanceDescIdAsc(userId);
        BigDecimal total = positions.stream().map(InvestmentPosition::getBalance).reduce(BigDecimal.ZERO, BigDecimal::add);
        Map<String, BigDecimal> byType = new TreeMap<>();
        positions.forEach(p -> byType.merge(p.getType(), p.getBalance(), BigDecimal::add));
        List<InvestmentSummaryDTO.TypeAmount> types = byType.entrySet().stream()
                .map(e -> new InvestmentSummaryDTO.TypeAmount(e.getKey(), MoneyUtil.scale(e.getValue()), percent(e.getValue(), total)))
                .sorted(Comparator.comparing(InvestmentSummaryDTO.TypeAmount::amount).reversed())
                .toList();
        Instant updatedAt = positions.stream().map(InvestmentPosition::getSyncedAt).max(Comparator.naturalOrder()).orElse(null);
        return new InvestmentSummaryDTO(MoneyUtil.scale(total), updatedAt, types);
    }

    /** Percentual com 2 casas; total zero devolve zero. */
    public static BigDecimal percent(BigDecimal part, BigDecimal total) {
        return total.signum() == 0 ? MoneyUtil.scale(null) : MoneyUtil.divide(part.multiply(HUNDRED), total);
    }
}
