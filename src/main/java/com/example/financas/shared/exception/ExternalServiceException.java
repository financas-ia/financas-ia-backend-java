package com.example.financas.shared.exception;

/** Falha em integracao externa (ex.: Pluggy). Vira 502 Bad Gateway. */
public class ExternalServiceException extends RuntimeException {
    public ExternalServiceException(String message) {
        super(message);
    }

    public ExternalServiceException(String message, Throwable cause) {
        super(message, cause);
    }
}
