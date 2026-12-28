package com.example.financas.investment.service;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/** Texto de busca do catalogo: maiusculas, sem acento e com espacos simples, igual na gravacao e na consulta. */
final class SearchText {

    private static final Pattern ACCENTS = Pattern.compile("\\p{M}+");
    private static final Pattern SPACES = Pattern.compile("[\\s\\p{Cntrl}]+");

    private SearchText() {
    }

    static String normalize(String text) {
        if (text == null) {
            return "";
        }
        String plain = ACCENTS.matcher(Normalizer.normalize(text, Normalizer.Form.NFD)).replaceAll("");
        return SPACES.matcher(plain).replaceAll(" ").trim().toUpperCase(Locale.ROOT);
    }

    /** Padrao de LIKE "em qualquer parte". Os curingas digitados viram texto comum, com {@code !} como escape. */
    static String likePattern(String search) {
        return "%" + normalize(search).replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
    }
}
