package com.example.financas.investment.service;

import com.example.financas.config.db.SystemContext;
import com.example.financas.investment.client.EconomicIndicatorProvider;
import com.example.financas.investment.domain.entity.MarketIndicator;
import com.example.financas.investment.domain.enums.IndicatorCode;
import com.example.financas.investment.repository.MarketIndicatorRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Indicadores gravados em banco. A atualizacao consulta so o que ainda nao foi buscado no dia; se a fonte falhar, o ultimo
 * valor continua com a data original. Nunca lanca por falha externa. Chamar fora de transacao.
 */
@Service
public class EconomicIndicatorService {

    private static final Logger log = LoggerFactory.getLogger(EconomicIndicatorService.class);
    private static final ZoneId SAO_PAULO = ZoneId.of("America/Sao_Paulo");

    private final EconomicIndicatorProvider provider;
    private final MarketIndicatorRepository repository;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    public EconomicIndicatorService(EconomicIndicatorProvider provider, MarketIndicatorRepository repository,
                                    PlatformTransactionManager transactionManager, Clock clock) {
        this.provider = provider;
        this.repository = repository;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    /** Usado pela recomendacao: cobre o job que nao rodou porque o servico dormia. */
    public List<MarketIndicator> current() {
        refresh();
        return readAll();
    }

    public void refresh() {
        LocalDate today = LocalDate.now(clock.withZone(SAO_PAULO));
        List<IndicatorCode> fresh = readAll().stream()
                .filter(i -> i.getFetchedAt().atZone(SAO_PAULO).toLocalDate().equals(today))
                .map(MarketIndicator::getCode).toList();
        List<MarketIndicator> fetched = new ArrayList<>();
        for (IndicatorCode code : IndicatorCode.values()) {
            if (fresh.contains(code)) {
                continue;
            }
            try {
                var observation = provider.latest(code);
                LocalDate date = observation.date().isAfter(today) ? today : observation.date();
                fetched.add(new MarketIndicator(code, code.series(), observation.value(), date, Instant.now(clock)));
            } catch (RuntimeException e) {
                log.warn("Indicador {} nao atualizado: {}", code, e.getClass().getSimpleName());
            }
        }
        if (!fetched.isEmpty()) {
            SystemContext.run("market:indicators-save",
                    () -> transactionTemplate.executeWithoutResult(status -> repository.saveAll(fetched)));
        }
    }

    private List<MarketIndicator> readAll() {
        return SystemContext.run("market:indicators-read", () -> transactionTemplate.execute(status ->
                repository.findAll().stream().sorted(Comparator.comparing(MarketIndicator::getCode)).toList()));
    }
}
