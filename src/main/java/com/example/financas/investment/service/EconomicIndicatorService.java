package com.example.financas.investment.service;

import com.example.financas.config.db.SystemContext;
import com.example.financas.investment.client.EconomicIndicatorProvider;
import com.example.financas.investment.domain.entity.MarketIndicator;
import com.example.financas.investment.domain.enums.IndicatorCode;
import com.example.financas.investment.repository.MarketIndicatorRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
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
    private static final Duration FAILURE_PAUSE = Duration.ofMinutes(10);
    private static final ZoneId SAO_PAULO = ZoneId.of("America/Sao_Paulo");

    private final EconomicIndicatorProvider provider;
    private final MarketIndicatorRepository repository;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;
    /** Depois de uma falha, espera antes de consultar de novo, para a fonte fora do ar nao atrasar cada chamada. */
    private volatile Instant retryAfter = Instant.MIN;

    public EconomicIndicatorService(EconomicIndicatorProvider provider, MarketIndicatorRepository repository,
                                    PlatformTransactionManager transactionManager, Clock clock) {
        this.provider = provider;
        this.repository = repository;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    /** Usado pela analise da carteira: cobre o job que nao rodou porque o servico dormia. */
    public List<MarketIndicator> current() {
        refresh();
        return readAll();
    }

    /** So o que esta gravado, sem consultar a fonte: o chat nao pode esperar por ela. */
    public List<MarketIndicator> stored() {
        return readAll();
    }

    public void refresh() {
        if (Instant.now(clock).isBefore(retryAfter)) {
            return;
        }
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
                retryAfter = Instant.now(clock).plus(FAILURE_PAUSE);
                log.warn("Indicador {} nao atualizado: {}", code, e.getClass().getSimpleName());
            }
        }
        if (!fetched.isEmpty()) {
            try {
                SystemContext.run("market:indicators-save",
                        () -> transactionTemplate.executeWithoutResult(status -> repository.saveAll(fetched)));
            } catch (DataAccessException e) {
                // Duas primeiras consultas do dia ao mesmo tempo: a outra ja gravou.
                log.warn("Indicadores nao gravados: {}", e.getClass().getSimpleName());
            }
        }
    }

    private List<MarketIndicator> readAll() {
        return SystemContext.run("market:indicators-read", () -> transactionTemplate.execute(status ->
                repository.findAll().stream().sorted(Comparator.comparing(MarketIndicator::getCode)).toList()));
    }
}
