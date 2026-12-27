package com.example.financas.investment.job;

import com.example.financas.investment.service.EconomicIndicatorService;
import com.example.financas.shared.metrics.JobMetrics;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Job diario dos indicadores do Banco Central. Sem consequencia se nao rodar: a recomendacao tambem atualiza. */
@Component
public class MarketIndicatorJob {

    private final EconomicIndicatorService indicatorService;
    private final JobMetrics jobMetrics;

    public MarketIndicatorJob(EconomicIndicatorService indicatorService, MeterRegistry meterRegistry) {
        this.indicatorService = indicatorService;
        this.jobMetrics = new JobMetrics(meterRegistry);
    }

    @Scheduled(cron = "${investment.indicators.cron:0 30 7 * * *}", zone = "America/Sao_Paulo")
    public void run() {
        jobMetrics.run("market.job", "market-indicators", indicatorService::refresh);
    }
}
