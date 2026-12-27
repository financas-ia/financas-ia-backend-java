package com.example.financas.investment.service;

import com.example.financas.investment.client.PluggyInvestment;
import com.example.financas.investment.client.PluggyInvestmentClient;
import com.example.financas.investment.domain.entity.InvestmentPosition;
import com.example.financas.investment.repository.InvestmentPositionRepository;
import com.example.financas.pluggy.domain.entity.Item;
import com.example.financas.pluggy.repository.ItemRepository;
import com.example.financas.shared.money.MoneyUtil;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Importa os investimentos de um item depois que contas e transacoes ja foram gravadas. Uma falha aqui nunca derruba a
 * sincronizacao: a carteira anterior e mantida, com log e metrica {@code investment.sync}. Roda no contexto do dono (RLS).
 */
@Service
public class InvestmentSyncService {

    private static final Logger log = LoggerFactory.getLogger(InvestmentSyncService.class);

    static final String TOTAL_WITHDRAWAL = "TOTAL_WITHDRAWAL";
    private static final String UNKNOWN = "OTHER";

    private final PluggyInvestmentClient client;
    private final InvestmentPositionRepository positionRepository;
    private final ItemRepository itemRepository;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;
    private final MeterRegistry meterRegistry;
    private final boolean sandboxOnly;

    public InvestmentSyncService(PluggyInvestmentClient client, InvestmentPositionRepository positionRepository,
                                 ItemRepository itemRepository, PlatformTransactionManager transactionManager,
                                 Clock clock, MeterRegistry meterRegistry,
                                 @Value("${investment.sync.sandbox-only:true}") boolean sandboxOnly) {
        this.client = client;
        this.positionRepository = positionRepository;
        this.itemRepository = itemRepository;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.clock = clock;
        this.meterRegistry = meterRegistry;
        this.sandboxOnly = sandboxOnly;
    }

    /** HTTP fora de transacao, gravacao numa transacao propria. Nunca lanca. */
    public void sync(String pluggyItemId) {
        String outcome = "failure";
        try {
            if (sandboxOnly && !client.isSandbox(pluggyItemId)) {
                outcome = "skipped";
                return;
            }
            List<PluggyInvestment> investments = client.fetchAll(pluggyItemId);
            transactionTemplate.executeWithoutResult(status ->
                    itemRepository.findByPluggyItemId(pluggyItemId).ifPresent(item -> save(investments, item)));
            outcome = "success";
        } catch (RuntimeException e) {
            log.warn("Pluggy: importacao de investimentos falhou ({}); carteira anterior mantida", e.getClass().getSimpleName());
        } finally {
            meterRegistry.counter("investment.sync", "outcome", outcome).increment();
        }
    }

    /** Item desconectado: a carteira dele sai da visao do usuario. Participa da transacao do chamador. */
    public void deactivateItem(UUID itemId) {
        positionRepository.softDeleteByItemId(itemId, Instant.now(clock));
    }

    private void save(List<PluggyInvestment> investments, Item item) {
        if (investments.isEmpty()) {
            // Mesma regra das contas: lista vazia pode ser resposta incompleta e nao remove nada.
            return;
        }
        Instant now = Instant.now(clock);
        Map<String, InvestmentPosition> existing = new HashMap<>();
        positionRepository.findByPluggyInvestmentIdIn(
                        investments.stream().map(PluggyInvestment::getId).filter(id -> id != null).distinct().toList())
                .forEach(p -> existing.put(p.getPluggyInvestmentId(), p));

        Set<String> active = new HashSet<>();
        Map<String, InvestmentPosition> toSave = new HashMap<>();
        int foreignCurrency = 0;
        for (PluggyInvestment investment : investments) {
            if (investment.getId() == null || TOTAL_WITHDRAWAL.equals(investment.getStatus())) {
                continue;
            }
            if (!MoneyUtil.isBrl(investment.getCurrencyCode())) {
                foreignCurrency++;
                continue;
            }
            InvestmentPosition position = toSave.computeIfAbsent(investment.getId(),
                    id -> existing.getOrDefault(id, new InvestmentPosition()));
            apply(investment, position, item, now);
            active.add(investment.getId());
        }
        if (foreignCurrency > 0) {
            log.warn("Pluggy: {} investimento(s) ignorado(s) por moeda diferente de BRL", foreignCurrency);
        }

        List<InvestmentPosition> changed = new ArrayList<>(toSave.values());
        for (InvestmentPosition position : positionRepository.findByItemIdAndDeletedAtIsNull(item.getId())) {
            if (!active.contains(position.getPluggyInvestmentId())) {
                position.setDeletedAt(now);
                changed.add(position);
            }
        }
        positionRepository.saveAll(changed);
    }

    private static void apply(PluggyInvestment source, InvestmentPosition target, Item item, Instant now) {
        target.setPluggyInvestmentId(source.getId());
        target.setUserId(item.getUser().getId());
        target.setItemId(item.getId());
        target.setType(source.getType() == null || source.getType().isBlank() ? UNKNOWN : cut(source.getType(), 40));
        target.setSubtype(cut(source.getSubtype(), 40));
        target.setCode(cut(source.getCode(), 60));
        target.setIsin(cut(source.getIsin(), 20));
        target.setName(source.getName() == null || source.getName().isBlank() ? "Investimento" : cut(source.getName(), 255));
        target.setIssuer(cut(source.getIssuer(), 255));
        target.setBalance(MoneyUtil.scale(source.getBalance()));
        target.setAmountOriginal(scale(source.getAmountOriginal(), 2));
        target.setAmountProfit(scale(source.getAmountProfit(), 2));
        target.setQuantity(scale(source.getQuantity(), 8));
        target.setUnitValue(scale(source.getValue(), 8));
        target.setRate(scale(source.getRate(), 6));
        target.setRateType(cut(source.getRateType(), 40));
        target.setFixedAnnualRate(scale(source.getFixedAnnualRate(), 6));
        target.setDueDate(date(source.getDueDate()));
        target.setReferenceDate(date(source.getDate()));
        target.setStatus(cut(source.getStatus(), 30));
        target.setSyncedAt(now);
        target.setDeletedAt(null);
    }

    /** Preserva o nulo: "nao informado" e diferente de zero. */
    private static BigDecimal scale(BigDecimal value, int scale) {
        return value == null ? null : value.setScale(scale, RoundingMode.HALF_UP);
    }

    private static String cut(String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max);
    }

    /** A Pluggy manda data e hora ISO; so o dia interessa. Formato inesperado vira nulo. */
    private static LocalDate date(String value) {
        if (value == null || value.length() < 10) {
            return null;
        }
        try {
            return LocalDate.parse(value.substring(0, 10));
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
