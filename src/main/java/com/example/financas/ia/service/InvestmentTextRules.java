package com.example.financas.ia.service;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Confere o texto do modelo contra o contexto que ele recebeu: valor em reais, percentual e codigo de ativo so passam se ja
 * estavam la. Tambem reconhece frase que diz o que fazer com o dinheiro. Nome de empresa por extenso nao e reconhecido, e a
 * lista de frases e uma barreira a mais, nao uma garantia.
 */
final class InvestmentTextRules {

    private static final Pattern PERCENT = Pattern.compile("(\\d[\\d.,]*)\\s*(?:%|por\\s+cento)", Pattern.CASE_INSENSITIVE);
    private static final Pattern REAIS = Pattern.compile("R\\$\\s*(\\d[\\d.,]*)|(\\d[\\d.,]*)\\s+(?:mil\\s+)?reais", Pattern.CASE_INSENSITIVE);
    /** Codigos da B3, como PETR4, HGLG11 e B3SA3. IPCA15 e indice, nao ativo. */
    private static final Pattern TICKER = Pattern.compile(
            "(?<![\\p{L}\\d])(?!IPCA)(?:[A-Z]{4}|[A-Z]\\d[A-Z]{2})\\d{1,2}(?![\\p{L}\\d])", Pattern.CASE_INSENSITIVE);

    private static final String ACTION = "(?:comprar|vender|manter|aumentar|reduzir|diminuir|trocar|resgatar|investir|aplicar|migrar"
            + "|diversificar|rebalancear|realocar|concentrar|buscar|considerar|evitar|priorizar)";
    /** Ordem ou indicacao clara; vale tambem para o chat livre. */
    private static final Pattern COMMAND = words("compre|invista|aplique|resgate\\s+(?:o|a|os|as|seu|sua|seus|suas|tudo|já)"
            + "|venda\\s+(?:seu|sua|seus|suas|tudo|já|parte)|(?<!não )(?:eu )?(?:recomendo|sugiro|aconselho|indico)"
            + "|(?:deve|deveria|precisa|convém|melhor|recomendável|aconselhável)\\s+(?:de\\s+)?" + ACTION
            + "|vale a pena " + ACTION);
    /** Na explicacao da carteira, tambem o conselho mais brando. */
    private static final Pattern SOFT_ADVICE = words("aumente|reduza|diminua|troque|migre|diversifique|rebalanceie|realoque|mantenha"
            + "|evite|priorize|considere|procure|busque|recomend\\p{L}*|suger\\p{L}*|sugir\\p{L}*|sugest\\p{L}*|aconselh\\p{L}*"
            + "|vale a pena|o ideal|(?:seria|é) (?:melhor|bom|importante|interessante|prudente) " + ACTION
            + "|você (?:pode|poderia) " + ACTION
            + "|adequad\\p{L}*|" + "(?:comprar|vender|aumentar|reduzir)\\s+(?:mais|sua|seu|suas|seus|a\\s+parcela|a\\s+exposição)");

    private InvestmentTextRules() {
    }

    private static Pattern words(String alternatives) {
        return Pattern.compile("(?<!\\p{L})(?:" + alternatives + ")(?!\\p{L})", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    }

    static boolean givesCommand(String text) {
        return COMMAND.matcher(text).find();
    }

    static boolean givesAdvice(String text) {
        return givesCommand(text) || SOFT_ADVICE.matcher(text).find();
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
