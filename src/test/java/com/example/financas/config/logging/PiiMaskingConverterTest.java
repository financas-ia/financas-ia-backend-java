package com.example.financas.config.logging;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.LoggingEvent;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PiiMaskingConverterTest {

    private String convert(String message) {
        Logger logger = new LoggerContext().getLogger("test");
        LoggingEvent event = new LoggingEvent("f", logger, Level.INFO, message, null, null);
        return new PiiMaskingConverter().convert(event);
    }

    @Test
    void convert_messageWithPii_neverShowsRawValues() {
        String out = convert("user fulano@email.com cpf 123.456.789-09 raw 12345678909 auth Bearer eyJabc.def.ghi fim");

        assertFalse(out.contains("fulano@email.com"));
        assertFalse(out.contains("123.456.789-09"));
        assertFalse(out.contains("12345678909"));
        assertFalse(out.contains("eyJabc"));
        assertTrue(out.contains("f***@email.com"));
    }

    @Test
    void convert_bareJwt_isMasked() {
        assertFalse(convert("token vazou eyJhbGciOi.eyJzdWIiOiIxIn0.assinatura_x").contains("eyJhbGciOi"));
    }

    @Test
    void convert_passwordKeyValue_isMasked() {
        String out = convert("login password=SuperSecreta1 senha: abc123 api_key=XYZ");

        assertFalse(out.contains("SuperSecreta1"));
        assertFalse(out.contains("abc123"));
        assertFalse(out.contains("XYZ"));
        assertTrue(out.contains("password=***"));
    }

    @Test
    void convert_textWithoutPii_isUnchanged() {
        String text = "Job mensal de budgets concluido: 42 usuarios em 2026-12 id=0190a1b2-c3d4-7e5f-8a9b-0c1d2e3f4a5b";

        assertEquals(text, convert(text));
    }

    @Test
    void mask_throwableMessage_isMaskedByThrowableConverter() {
        Logger logger = new LoggerContext().getLogger("test");
        LoggingEvent event = new LoggingEvent("f", logger, Level.ERROR, "erro", new IllegalStateException("falha para a@b.com"), null);
        String out = new PiiMaskingThrowableConverter().convert(event);

        assertFalse(out.contains("a@b.com"));
    }

    @Test
    void mask_nullAndEmpty_areSafe() {
        assertEquals(null, PiiMasker.mask(null));
        assertEquals("", PiiMasker.mask(""));
    }

    @Test
    void convert_accentedEmail_isFullyMasked() {
        String out = convert("contato joão@x.com fim");

        assertFalse(out.contains("joã"));
        assertTrue(out.contains("***@x.com"));
    }

    @Test
    void convert_jsonTokenField_isMasked() {
        String out = convert("body {\"token\":\"abc123\",\"ok\":true}");

        assertFalse(out.contains("abc123"));
        assertTrue(out.contains("\"ok\":true"));
    }
}
