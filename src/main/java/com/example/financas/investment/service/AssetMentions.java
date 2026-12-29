package com.example.financas.investment.service;

import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Ativos citados em uma pergunta, sem chamada ao modelo: codigos da B3 escritos e nomes de uma lista curta. A lista so
 * reconhece o nome (nao vai ao prompt nem a tela); o codigo que vale e o do catalogo.
 */
final class AssetMentions {

    /** Nome normalizado ({@link SearchText#normalize}) para a raiz do codigo. */
    private static final Map<String, String> NAMES = Map.ofEntries(
            Map.entry("PETROBRAS", "PETR"), Map.entry("VALE", "VALE"), Map.entry("ITAU", "ITUB"),
            Map.entry("ITAU UNIBANCO", "ITUB"), Map.entry("ITAUSA", "ITSA"), Map.entry("BRADESCO", "BBDC"),
            Map.entry("BANCO DO BRASIL", "BBAS"), Map.entry("SANTANDER", "SANB"), Map.entry("BTG", "BPAC"),
            Map.entry("AMBEV", "ABEV"), Map.entry("WEG", "WEGE"), Map.entry("MAGAZINE LUIZA", "MGLU"),
            Map.entry("MAGALU", "MGLU"), Map.entry("GERDAU", "GGBR"), Map.entry("USIMINAS", "USIM"),
            Map.entry("CSN", "CSNA"), Map.entry("SUZANO", "SUZB"), Map.entry("KLABIN", "KLBN"), Map.entry("TAESA", "TAEE"),
            Map.entry("CEMIG", "CMIG"), Map.entry("COPEL", "CPLE"), Map.entry("SABESP", "SBSP"),
            Map.entry("LOCALIZA", "RENT"), Map.entry("RENNER", "LREN"), Map.entry("RAIA DROGASIL", "RADL"),
            Map.entry("COSAN", "CSAN"), Map.entry("TOTVS", "TOTS"));

    private static final Set<String> BANKS = Set.of("ITUB", "BBDC", "BBAS", "SANB", "BPAC");

    private static final Pattern NAME = whole(NAMES.keySet().stream()
            .sorted(Comparator.comparingInt(String::length).reversed()).collect(Collectors.joining("|")));
    /** Mesmo formato de {@link B3Ticker}. IPCA15 e indice, nao ativo. */
    private static final Pattern CODE = whole("(?!IPCA)(?:[A-Z]{4}|[A-Z]\\d[A-Z]{2})\\d{1,2}");
    /** Com um destes, o nome do banco fala de produto, e nao da acao. */
    private static final Pattern BANK_PRODUCT = whole("CDBS?|LCIS?|LCAS?|POUPANCA|CONTAS?|FUNDOS?|TESOURO");
    /** "Vale" tambem e verbo: so conta como empresa depois destas palavras. */
    private static final Pattern BEFORE_VALE = Pattern.compile("(?<![\\p{L}\\d])(?:A|DA|NA|PELA|ACOES) $");
    private static final Pattern WORTH_IT = Pattern.compile("^[^\\p{L}\\d]*A PENA(?![\\p{L}\\d])");

    private AssetMentions() {
    }

    /** {@code codes}: escritos na pergunta; {@code roots}: dos nomes citados sem codigo escrito. Na ordem da mensagem. */
    record Mentions(List<String> codes, List<String> roots) {
        boolean isEmpty() {
            return codes.isEmpty() && roots.isEmpty();
        }
    }

    static Mentions find(String question) {
        String text = SearchText.normalize(question);
        Set<String> codes = new LinkedHashSet<>();
        Matcher code = CODE.matcher(text);
        while (code.find()) {
            codes.add(code.group());
        }
        Set<String> written = codes.stream().map(AssetMentions::root).collect(Collectors.toSet());
        boolean bankProduct = BANK_PRODUCT.matcher(text).find();
        Set<String> roots = new LinkedHashSet<>();
        Matcher name = NAME.matcher(text);
        while (name.find()) {
            String root = NAMES.get(name.group());
            if (written.contains(root) || bankProduct && BANKS.contains(root)
                    || root.equals("VALE") && !isCompanyVale(text, name.start(), name.end())) {
                continue;
            }
            roots.add(root);
        }
        return new Mentions(List.copyOf(codes), List.copyOf(roots));
    }

    static String root(String code) {
        return code.replaceAll("\\d{1,2}$", "");
    }

    private static boolean isCompanyVale(String text, int start, int end) {
        if (WORTH_IT.matcher(text.substring(end)).find()) {
            return false;
        }
        return text.replaceAll("[^\\p{L}\\d]+", " ").trim().equals("VALE")
                || BEFORE_VALE.matcher(text.substring(0, start)).find();
    }

    private static Pattern whole(String alternatives) {
        return Pattern.compile("(?<![\\p{L}\\d])(?:" + alternatives + ")(?![\\p{L}\\d])");
    }
}
