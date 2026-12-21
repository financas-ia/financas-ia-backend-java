package com.example.financas.config.logging;

import ch.qos.logback.classic.pattern.ThrowableProxyConverter;
import ch.qos.logback.classic.spi.IThrowableProxy;

/** Conversor Logback ({@code %piiEx}): stack trace com PII mascarada (mensagens de excecao podem trazer e-mail/CPF). */
public class PiiMaskingThrowableConverter extends ThrowableProxyConverter {

    @Override
    protected String throwableProxyToString(IThrowableProxy tp) {
        return PiiMasker.mask(super.throwableProxyToString(tp));
    }
}
