package com.example.financas.investment.job;

import com.example.financas.investment.service.QuoteRefreshService;
import com.example.financas.shared.metrics.JobMetrics;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Cotacoes em dias uteis, depois do fechamento da B3. Cada ativo diferente nas carteiras gasta uma consulta por dia. */
@Component
public class QuoteRefreshJob {

    private final QuoteRefreshService refreshService;
    private final JobMetrics jobMetrics;

    public QuoteRefreshJob(QuoteRefreshService refreshService, MeterRegistry meterRegistry) {
        this.refreshService = refreshService;
        this.jobMetrics = new JobMetrics(meterRegistry);
    }

    @Scheduled(cron = "${investment.quotes.cron:0 0 19 * * MON-FRI}", zone = "America/Sao_Paulo")
    public void run() {
        jobMetrics.run("market.job", "asset-quotes", refreshService::refresh);
    }
}
