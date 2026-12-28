package com.example.financas.investment.job;

import com.example.financas.investment.service.MarketCatalogService;
import com.example.financas.shared.metrics.JobMetrics;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Catalogo da B3 em dias uteis, depois do job de cotacoes: a fonte aceita uma consulta por vez. */
@Component
public class MarketCatalogJob {

    private final MarketCatalogService catalogService;
    private final JobMetrics jobMetrics;

    public MarketCatalogJob(MarketCatalogService catalogService, MeterRegistry meterRegistry) {
        this.catalogService = catalogService;
        this.jobMetrics = new JobMetrics(meterRegistry);
    }

    @Scheduled(cron = "${investment.catalog.cron:0 30 19 * * MON-FRI}", zone = "America/Sao_Paulo")
    public void run() {
        jobMetrics.run("market.job", "market-catalog", catalogService::refresh);
    }
}
