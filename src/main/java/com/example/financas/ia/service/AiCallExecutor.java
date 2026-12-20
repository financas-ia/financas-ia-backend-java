package com.example.financas.ia.service;

import com.example.financas.ia.config.AiProperties;
import com.example.financas.shared.exception.ServiceUnavailableException;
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

    public AiCallExecutor(AiProperties properties) {
        this.properties = properties;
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

    public <T> T call(Supplier<T> action) {
        Future<T> future;
        try {
            future = executor.submit(action::get);
        } catch (RejectedExecutionException ex) {
            log.warn("AI call rejected: executor saturated");
            throw new ServiceUnavailableException(UNAVAILABLE_MESSAGE, ex);
        }
        try {
            T result = future.get(properties.timeout().toMillis(), TimeUnit.MILLISECONDS);
            if (result == null) {
                log.warn("AI call returned an empty response");
                throw new ServiceUnavailableException(UNAVAILABLE_MESSAGE);
            }
            return result;
        } catch (TimeoutException ex) {
            future.cancel(true);
            log.warn("AI call failed: {}", ex.getClass().getSimpleName());
            throw new ServiceUnavailableException(UNAVAILABLE_MESSAGE, ex);
        } catch (ExecutionException ex) {
            Throwable cause = ex.getCause() == null ? ex : ex.getCause();
            log.warn("AI call failed: {}", cause.getClass().getSimpleName());
            throw new ServiceUnavailableException(UNAVAILABLE_MESSAGE);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            future.cancel(true);
            throw new ServiceUnavailableException(UNAVAILABLE_MESSAGE);
        }
    }

    @PreDestroy
    void shutdown() {
        executor.shutdownNow();
    }
}
