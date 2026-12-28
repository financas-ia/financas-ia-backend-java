package com.example.financas.investment.service;

import com.example.financas.investment.repository.AssetQuoteRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;

/** Reserva da cota da brapi. As reservas de uma consulta valem todas ou nenhuma. Chamar no contexto de sistema. */
@Component
public class MarketDataQuota {

    private static final ZoneId SAO_PAULO = ZoneId.of("America/Sao_Paulo");

    private final AssetQuoteRepository usageRepository;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;
    private final int monthlyLimit;

    public MarketDataQuota(AssetQuoteRepository usageRepository, PlatformTransactionManager transactionManager, Clock clock,
                           @Value("${investment.quotes.monthly-limit:900}") int monthlyLimit) {
        this.usageRepository = usageRepository;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.clock = clock;
        this.monthlyLimit = monthlyLimit;
    }

    /**
     * Reserva uma consulta no teto mensal geral e nos limites informados. O teto geral, disputado por todos, fica por ultimo
     * para ficar bloqueado o menor tempo possivel.
     */
    public boolean reserveRequest(Limit... limits) {
        LocalDate today = LocalDate.now(clock.withZone(SAO_PAULO));
        return Boolean.TRUE.equals(transactionTemplate.execute(status -> {
            for (Limit limit : limits) {
                String period = limit.monthly() ? YearMonth.from(today).toString() : today.toString();
                if (usageRepository.reserve(limit.counter(), period, limit.max()) != 1) {
                    status.setRollbackOnly();
                    return false;
                }
            }
            if (usageRepository.reserve(QuoteRefreshService.REQUESTS, YearMonth.from(today).toString(), monthlyLimit) != 1) {
                status.setRollbackOnly();
                return false;
            }
            return true;
        }));
    }

    record Limit(String counter, boolean monthly, int max) {

        static Limit daily(String counter, int max) {
            return new Limit(counter, false, max);
        }

        static Limit monthly(String counter, int max) {
            return new Limit(counter, true, max);
        }
    }
}
