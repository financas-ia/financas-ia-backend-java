package com.example.financas.pluggy.service;

import com.example.financas.shared.exception.ExternalServiceException;
import com.example.financas.shared.exception.NotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import retrofit2.Call;
import retrofit2.Response;

import java.io.IOException;
import java.util.function.Supplier;

/**
 * Executa chamadas HTTP da Pluggy e converte falhas em excecoes de dominio. As mensagens sao genericas: o corpo da
 * resposta da Pluggy nunca e lido nem repassado ao cliente (so o status HTTP vai para o log).
 */
public final class PluggyCalls {

    public static final String UNAVAILABLE_MESSAGE = "Servico de Open Finance indisponivel no momento";

    private static final Logger log = LoggerFactory.getLogger(PluggyCalls.class);

    private PluggyCalls() {
    }

    /**
     * Como {@link #execute(Call, String)}, mas repete (chamada nova a cada tentativa) quando a Pluggy responde 429
     * ou 5xx, ou quando ha falha de rede, com backoff exponencial. Esgotadas as tentativas, lanca
     * {@link ExternalServiceException} generica.
     */
    public static <T> T executeWithRetry(Supplier<Call<T>> callFactory, String operation, int maxAttempts,
                                         long backoffMillis) {
        ExternalServiceException last = null;
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                return execute(callFactory.get(), operation);
            } catch (TransientFailure e) {
                last = e;
                if (attempt < maxAttempts) {
                    log.warn("Pluggy: {} falhou (tentativa {}/{}), nova tentativa", operation, attempt, maxAttempts);
                    sleep(backoffMillis * (1L << (attempt - 1)));
                }
            }
        }
        throw last != null ? new ExternalServiceException(last.getMessage(), last.getCause())
                : new ExternalServiceException(UNAVAILABLE_MESSAGE);
    }

    private static void sleep(long millis) {
        if (millis <= 0) {
            return;
        }
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ExternalServiceException(UNAVAILABLE_MESSAGE, e);
        }
    }

    /** Falha transitoria (rede, 429, 5xx) que {@link #executeWithRetry} pode repetir. */
    private static final class TransientFailure extends ExternalServiceException {
        private TransientFailure(String message, Throwable cause) {
            super(message, cause);
        }
    }

    public static <T> T execute(Call<T> call, String operation) {
        return execute(call, operation, null);
    }

    /** Se {@code notFoundMessage} nao for nulo, o HTTP 404 da Pluggy vira {@link NotFoundException}. */
    public static <T> T execute(Call<T> call, String operation, String notFoundMessage) {
        Response<T> response;
        try {
            response = call.execute();
        } catch (IOException e) {
            log.warn("Pluggy: falha de rede ou timeout em {}: {}", operation, e.getClass().getSimpleName());
            throw new TransientFailure(UNAVAILABLE_MESSAGE, e);
        }
        if (!response.isSuccessful()) {
            log.warn("Pluggy: {} respondeu HTTP {}", operation, response.code());
            if (response.code() == 404 && notFoundMessage != null) {
                throw new NotFoundException(notFoundMessage);
            }
            if (response.code() == 429 || response.code() >= 500) {
                throw new TransientFailure(UNAVAILABLE_MESSAGE, null);
            }
            throw new ExternalServiceException(UNAVAILABLE_MESSAGE);
        }
        if (response.body() == null) {
            log.warn("Pluggy: {} respondeu sem corpo", operation);
            throw new ExternalServiceException(UNAVAILABLE_MESSAGE);
        }
        return response.body();
    }
}
