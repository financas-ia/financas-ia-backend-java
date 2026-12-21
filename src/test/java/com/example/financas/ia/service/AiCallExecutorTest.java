package com.example.financas.ia.service;

import com.example.financas.ia.config.AiProperties;
import com.example.financas.shared.exception.ServiceUnavailableException;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AiCallExecutorTest {

    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();

    private AiCallExecutor executor(Duration timeout) {
        return new AiCallExecutor(new AiProperties(timeout, null, null, null), meters);
    }

    @Test
    void call_success_returnsResult() {
        assertEquals("ok", executor(Duration.ofSeconds(2)).call("chat", () -> "ok"));
    }

    @Test
    void call_providerThrows_convertsTo503WithoutProviderMessage() {
        ServiceUnavailableException ex = assertThrows(ServiceUnavailableException.class,
                () -> executor(Duration.ofSeconds(2)).call("chat", () -> {
                    throw new IllegalStateException("quota exceeded key=AIza-segredo");
                }));

        assertFalse(ex.getMessage().contains("AIza"));
        assertEquals("Assistente indisponível no momento", ex.getMessage());
    }

    @Test
    void call_timeout_throwsServiceUnavailable() {
        assertThrows(ServiceUnavailableException.class, () -> executor(Duration.ofMillis(100)).call("chat", () -> {
            try {
                Thread.sleep(5000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return "tarde";
        }));
    }

    @Test
    void call_nullResponse_throwsServiceUnavailable() {
        assertThrows(ServiceUnavailableException.class, () -> executor(Duration.ofSeconds(2)).call("chat", () -> null));
    }

    private long count(String operation, String outcome) {
        return meters.get("ai.call").tag("operation", operation).tag("outcome", outcome).timer().count();
    }

    @Test
    void call_success_recordsSuccessMetric() {
        executor(Duration.ofSeconds(2)).call("insight", () -> "ok");

        assertEquals(1, count("insight", "success"));
    }

    @Test
    void call_providerThrows_recordsErrorMetricAndKeeps503() {
        assertThrows(ServiceUnavailableException.class, () -> executor(Duration.ofSeconds(2)).call("chat", () -> {
            throw new IllegalStateException("x");
        }));

        assertEquals(1, count("chat", "error"));
    }

    @Test
    void call_nullResponse_recordsEmptyMetric() {
        assertThrows(ServiceUnavailableException.class, () -> executor(Duration.ofSeconds(2)).call("categorization", () -> null));

        assertEquals(1, count("categorization", "empty"));
    }

    @Test
    void call_timeout_recordsTimeoutMetric() {
        assertThrows(ServiceUnavailableException.class, () -> executor(Duration.ofMillis(100)).call("chat", () -> {
            try {
                Thread.sleep(5000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return "tarde";
        }));

        assertEquals(1, count("chat", "timeout"));
    }

    @Test
    void call_saturated_recordsSaturatedMetric() throws Exception {
        AiCallExecutor ex = executor(Duration.ofMillis(300));
        java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        java.util.List<Thread> threads = new java.util.ArrayList<>();
        // 8 threads + fila de 16 = 24 tarefas pendentes; a 25a e rejeitada.
        for (int i = 0; i < 24; i++) {
            Thread t = new Thread(() -> {
                try {
                    ex.call("chat", () -> {
                        try {
                            release.await();
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        }
                        return "x";
                    });
                } catch (ServiceUnavailableException ignored) {
                    // timeout esperado
                }
            });
            t.start();
            threads.add(t);
        }
        Thread.sleep(150);
        try {
            assertThrows(ServiceUnavailableException.class, () -> ex.call("chat", () -> "y"));
        } finally {
            release.countDown();
            for (Thread t : threads) {
                t.join(2000);
            }
        }

        assertEquals(1, count("chat", "saturated"));
    }

    @Test
    void call_metricsUseOnlyClosedTagSet() {
        executor(Duration.ofSeconds(2)).call("chat", () -> "ok");

        meters.getMeters().forEach(m -> m.getId().getTags().forEach(t ->
                assertTrue(java.util.Set.of("operation", "outcome").contains(t.getKey()))));
    }
}
