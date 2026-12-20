package com.example.financas.pluggy.service;

import com.example.financas.shared.exception.ExternalServiceException;
import com.example.financas.shared.exception.NotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import retrofit2.Call;
import retrofit2.Response;

import java.io.IOException;

/**
 * Executa chamadas HTTP da Pluggy e converte falhas em excecoes de dominio. As mensagens sao genericas: o corpo da
 * resposta da Pluggy nunca e lido nem repassado ao cliente (so o status HTTP vai para o log).
 */
public final class PluggyCalls {

    public static final String UNAVAILABLE_MESSAGE = "Servico de Open Finance indisponivel no momento";

    private static final Logger log = LoggerFactory.getLogger(PluggyCalls.class);

    private PluggyCalls() {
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
            throw new ExternalServiceException(UNAVAILABLE_MESSAGE, e);
        }
        if (!response.isSuccessful()) {
            log.warn("Pluggy: {} respondeu HTTP {}", operation, response.code());
            if (response.code() == 404 && notFoundMessage != null) {
                throw new NotFoundException(notFoundMessage);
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
