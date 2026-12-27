package com.example.financas.ia.service;

import com.example.financas.config.logging.PiiMasker;

/** Texto externo (nome de categoria, de ativo) que entra no contexto do modelo: vira uma linha curta, sem delimitadores. */
final class PromptSanitizer {

    private PromptSanitizer() {
    }

    /** Remove controle, quebras de linha e {@code <>{}}, limita o tamanho e devolve {@code fallback} se nada sobrar. */
    static String clean(String text, int maxLength, String fallback) {
        if (text == null) {
            return fallback;
        }
        String clean = text.replaceAll("[\\p{Cntrl}\\p{Zl}\\p{Zp}<>{}]", " ").replaceAll("\\s+", " ").trim();
        if (clean.length() > maxLength) {
            clean = clean.substring(0, maxLength);
        }
        return clean.isEmpty() ? fallback : clean;
    }

    /** Como {@link #clean}, mascarando antes e-mail e CPF. */
    static String cleanMasked(String text, int maxLength, String fallback) {
        return clean(text == null ? null : PiiMasker.mask(text), maxLength, fallback);
    }
}
