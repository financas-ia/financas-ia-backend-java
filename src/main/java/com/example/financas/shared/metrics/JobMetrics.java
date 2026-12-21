package com.example.financas.shared.metrics;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * Instrumenta a execucao de um job agendado: {@code Timer <metric>} e {@code Counter <metric>.runs} (tag
 * {@code outcome=success|failure}), ambos com a tag {@code job}. Tambem define um correlationId proprio da execucao
 * ({@code job:<nome>:<8 hex>}) no MDC. Falha ao registrar metrica nunca derruba o job, e a excecao do job e relancada
 * sem alteracao. Sem tags por usuario ou recurso.
 */
public class JobMetrics {

    private static final Logger log = LoggerFactory.getLogger(JobMetrics.class);
    private static final String CORRELATION_KEY = "correlationId";

    private final MeterRegistry registry;

    public JobMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    public void run(String metric, String job, Runnable body) {
        String previousId = MDC.get(CORRELATION_KEY);
        MDC.put(CORRELATION_KEY, "job:" + job + ":" + UUID.randomUUID().toString().substring(0, 8));
        long start = System.nanoTime();
        String outcome = "failure";
        try {
            body.run();
            outcome = "success";
        } finally {
            record(metric, job, outcome, System.nanoTime() - start);
            if (previousId == null) {
                MDC.remove(CORRELATION_KEY);
            } else {
                MDC.put(CORRELATION_KEY, previousId);
            }
        }
    }

    private void record(String metric, String job, String outcome, long nanos) {
        try {
            Timer.builder(metric).tag("job", job).register(registry).record(nanos, TimeUnit.NANOSECONDS);
            registry.counter(metric + ".runs", "job", job, "outcome", outcome).increment();
        } catch (RuntimeException e) {
            log.debug("Falha ao registrar metrica do job: {}", e.getClass().getSimpleName());
        }
    }
}
