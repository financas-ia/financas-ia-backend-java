package com.example.financas.ia.service;

import com.example.financas.ia.config.AiProperties;
import com.example.financas.shared.exception.ServiceUnavailableException;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AiCallExecutorTest {

    private AiCallExecutor executor(Duration timeout) {
        return new AiCallExecutor(new AiProperties(timeout, null, null, null));
    }

    @Test
    void call_success_returnsResult() {
        assertEquals("ok", executor(Duration.ofSeconds(2)).call(() -> "ok"));
    }

    @Test
    void call_providerThrows_convertsTo503WithoutProviderMessage() {
        ServiceUnavailableException ex = assertThrows(ServiceUnavailableException.class,
                () -> executor(Duration.ofSeconds(2)).call(() -> {
                    throw new IllegalStateException("quota exceeded key=AIza-segredo");
                }));

        assertFalse(ex.getMessage().contains("AIza"));
        assertEquals("Assistente indisponível no momento", ex.getMessage());
    }

    @Test
    void call_timeout_throwsServiceUnavailable() {
        assertThrows(ServiceUnavailableException.class, () -> executor(Duration.ofMillis(100)).call(() -> {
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
        assertThrows(ServiceUnavailableException.class, () -> executor(Duration.ofSeconds(2)).call(() -> null));
    }
}
