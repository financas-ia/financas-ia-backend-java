package com.example.financas.ia.service;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Confere o texto do modelo contra o contexto que ele recebeu: valor em reais, percentual e codigo de ativo so passam se ja
 * estavam la. Nome de empresa por extenso nao e reconhecido.
 */
final class InvestmentTextRules {

    private static final Pattern PERCENT = Pattern.compile("(\\d[\\d.,]*)\\s*(?:%|por\\s+cento)", Pattern.CASE_INSENSITIVE);
    private static final Pattern REAIS = Pattern.compile("R\\$\\s*(\\d[\\d.,]*)|(\\d[\\d.,]*)\\s+(?:mil\\s+)?reais", Pattern.CASE_INSENSITIVE);
    /** Codigos da B3, como PETR4, HGLG11 e B3SA3. IPCA15 e indice, nao ativo. */
    private static final Pattern TICKER = Pattern.compile(
            "(?<![\\p{L}\\d])(?!IPCA)(?:[A-Z]{4}|[A-Z]\\d[A-Z]{2})\\d{1,2}(?![\\p{L}\\d])", Pattern.CASE_INSENSITIVE);

    private InvestmentTextRules() {
    }

    static boolean onlyUsesContext(String text, String context) {
        return amounts(PERCENT, context).containsAll(amounts(PERCENT, text))
                && amounts(REAIS, context).containsAll(amounts(REAIS, text))
                && tickers(context).containsAll(tickers(text));
    }

    static Set<String> tickers(String text) {
        Set<String> found = new HashSet<>();
        Matcher m = TICKER.matcher(text);
        while (m.find()) {
            found.add(m.group().toUpperCase(Locale.ROOT));
        }
        return found;
    }

    private static Set<BigDecimal> amounts(Pattern pattern, String text) {
        Set<BigDecimal> found = new HashSet<>();
        Matcher m = pattern.matcher(text);
        while (m.find()) {
            String raw = m.group(1) != null ? m.group(1) : m.group(2);
            found.add(parse(raw));
        }
        return found;
    }

    /** Formato brasileiro: ponto separa milhar e virgula, decimal. Ilegivel vira -1, que nunca esta no contexto. */
    private static BigDecimal parse(String raw) {
        try {
            String digits = raw.replaceAll("[.,]+$", "").replace(".", "").replace(',', '.');
            return new BigDecimal(digits).stripTrailingZeros();
        } catch (NumberFormatException e) {
            return BigDecimal.ONE.negate();
        }
    }
}
