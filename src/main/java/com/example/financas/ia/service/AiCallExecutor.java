package com.example.financas.ia.service;

import com.example.financas.ia.config.AiProperties;
import com.example.financas.shared.exception.ServiceUnavailableException;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

/**
 * Executa chamadas ao Gemini com timeout ({@code financas.ai.timeout}) e converte qualquer falha
 * (excecao, timeout, fila cheia, resposta nula) em {@link ServiceUnavailableException}.
 * A chamada roda em outra thread: o supplier nao pode depender de transacao, SecurityContext nem contexto RLS.
 * Loga so o tipo da excecao, nunca prompt nem mensagem do provedor.
 */
@Component
public class AiCallExecutor {

    private static final Logger log = LoggerFactory.getLogger(AiCallExecutor.class);

    public static final String UNAVAILABLE_MESSAGE = "Assistente indisponível no momento";

    private static final int THREADS = 8;
    private static final int QUEUE_CAPACITY = 16;

    private final AiProperties properties;
    private final ThreadPoolExecutor executor;
    private final MeterRegistry meterRegistry;

    public AiCallExecutor(AiProperties properties, MeterRegistry meterRegistry) {
        this.properties = properties;
        this.meterRegistry = meterRegistry;
        AtomicInteger seq = new AtomicInteger();
        ThreadFactory factory = r -> {
            Thread t = new Thread(r, "ai-call-" + seq.incrementAndGet());
            t.setDaemon(true);
            return t;
        };
        this.executor = new ThreadPoolExecutor(THREADS, THREADS, 30, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(QUEUE_CAPACITY), factory, new ThreadPoolExecutor.AbortPolicy());
        this.executor.allowCoreThreadTimeOut(true);
    }

    /**
     * @param operation tag da metrica {@code ai.call}: {@code chat}, {@code investment-chat}, {@code insight} ou {@code categorization}.
     */
    public <T> T call(String operation, Supplier<T> action) {
        long start = System.nanoTime();
        String outcome = "error";
        try {
            T result = execute(action);
            outcome = "success";
            return result;
        } catch (AiOutcomeException ex) {
            outcome = ex.outcome;
            throw ex.unavailable;
        } finally {
            record(operation, outcome, System.nanoTime() - start);
        }
    }

    private <T> T execute(Supplier<T> action) {
        Future<T> future;
        try {
            future = executor.submit(action::get);
        } catch (RejectedExecutionException ex) {
            log.warn("AI call rejected: executor saturated");
            throw new AiOutcomeException("saturated", new ServiceUnavailableException(UNAVAILABLE_MESSAGE, ex));
        }
        try {
            T result = future.get(properties.timeout().toMillis(), TimeUnit.MILLISECONDS);
            if (result == null) {
                log.warn("AI call returned an empty response");
                throw new AiOutcomeException("empty", new ServiceUnavailableException(UNAVAILABLE_MESSAGE));
            }
            return result;
        } catch (TimeoutException ex) {
            future.cancel(true);
            log.warn("AI call failed: {}", ex.getClass().getSimpleName());
            throw new AiOutcomeException("timeout", new ServiceUnavailableException(UNAVAILABLE_MESSAGE, ex));
        } catch (ExecutionException ex) {
            Throwable cause = ex.getCause() == null ? ex : ex.getCause();
            log.warn("AI call failed: {}", cause.getClass().getSimpleName());
            throw new AiOutcomeException("error", new ServiceUnavailableException(UNAVAILABLE_MESSAGE));
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            future.cancel(true);
            throw new AiOutcomeException("error", new ServiceUnavailableException(UNAVAILABLE_MESSAGE));
        }
    }

    /** A metrica nunca altera o resultado nem propaga erro; tags de conjunto fechado, sem usuario nem prompt. */
    private void record(String operation, String outcome, long nanos) {
        try {
            Timer.builder("ai.call").tag("operation", operation).tag("outcome", outcome)
                    .register(meterRegistry).record(nanos, TimeUnit.NANOSECONDS);
        } catch (RuntimeException e) {
            log.debug("Falha ao registrar metrica de IA: {}", e.getClass().getSimpleName());
        }
    }

    /** Carrega o desfecho (tag da metrica) junto com a excecao de dominio que o chamador deve receber. */
    private static final class AiOutcomeException extends RuntimeException {
        private final String outcome;
        private final ServiceUnavailableException unavailable;

        AiOutcomeException(String outcome, ServiceUnavailableException unavailable) {
            super(null, null, false, false);
            this.outcome = outcome;
            this.unavailable = unavailable;
        }
    }

    @PreDestroy
    void shutdown() {
        executor.shutdownNow();
    }
}
