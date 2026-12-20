package com.example.financas.shared.exception;

/** Servico dependente indisponivel (ex.: Gemini). Vira 503 com mensagem generica, sem vazar detalhes do provedor. */
public class ServiceUnavailableException extends RuntimeException {

    public ServiceUnavailableException(String message) {
        super(message);
    }

    public ServiceUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
