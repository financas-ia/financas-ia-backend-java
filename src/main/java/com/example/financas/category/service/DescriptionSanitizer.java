package com.example.financas.category.service;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Prepara a descricao para ir ao modelo: mascara dado pessoal na descricao ORIGINAL (antes de normalizar, senao o
 * e-mail ja virou palavras) e depois normaliza ({@link DescriptionNormalizer}).
 *
 * <p>Mascara e-mail, URL, CNPJ, CPF, telefone e sequencias de 6+ digitos (a normalizacao ainda remove qualquer
 * numero de 2+ digitos). Nomes de pessoa nao sao detectaveis de forma confiavel: em transferencias, tudo apos o
 * prefixo ({@code pix}, {@code ted}, {@code doc}, {@code transferencia}, {@code transf}) e descartado. Limite
 * conhecido: nome de pessoa em descricao sem esses prefixos (ex.: "Maria Souza") ainda segue ao modelo.
 */
public final class DescriptionSanitizer {

    /** Tamanho maximo do texto que vai ao modelo; a chave das regras (normalizacao) nao e afetada. */
    public static final int MAX_LENGTH = 80;

    private static final Pattern EMAIL = Pattern.compile("[\\p{L}\\p{N}_.+%-]+@[\\p{L}\\p{N}-]+(?:\\.[\\p{L}\\p{N}-]+)+");
    private static final Pattern URL = Pattern.compile("(?i)(?:https?://|www\\.)\\S+");
    private static final Pattern CNPJ = Pattern.compile("\\d{2}\\.?\\d{3}\\.?\\d{3}/?\\d{4}-?\\d{2}");
    private static final Pattern CPF = Pattern.compile("\\d{3}\\.?\\d{3}\\.?\\d{3}-?\\d{2}");
    private static final Pattern PHONE = Pattern.compile("(?:\\+?55[\\s.-]?)?\\(?\\d{2}\\)?[\\s.-]?9?\\d{4}[\\s.-]?\\d{4}");
    private static final Pattern LONG_DIGITS = Pattern.compile("\\d[\\d.\\-/]{4,}\\d");
    private static final Set<String> TRANSFER_PREFIXES = Set.of("pix", "ted", "doc", "transferencia", "transf");

    private DescriptionSanitizer() {
    }

    /** Descricao normalizada, sem dado pessoal detectavel e cortada em {@value #MAX_LENGTH}; vazio se nada sobra. */
    public static String sanitize(String description) {
        if (description == null) {
            return "";
        }
        String text = description;
        for (Pattern p : new Pattern[]{EMAIL, URL, CNPJ, CPF, PHONE, LONG_DIGITS}) {
            text = p.matcher(text).replaceAll(" ");
        }
        String normalized = DescriptionNormalizer.normalize(text);
        String[] tokens = normalized.split(" ");
        StringBuilder out = new StringBuilder();
        for (String token : tokens) {
            if (token.isEmpty()) {
                continue;
            }
            if (out.length() > 0) {
                out.append(' ');
            }
            out.append(token);
            if (TRANSFER_PREFIXES.contains(token.toLowerCase(Locale.ROOT))) {
                break;
            }
        }
        return truncate(out.toString());
    }

    /** Corta no limite de palavra; uma palavra maior que o limite e cortada no meio. */
    private static String truncate(String text) {
        if (text.length() <= MAX_LENGTH) {
            return text;
        }
        int space = text.lastIndexOf(' ', MAX_LENGTH);
        return text.substring(0, space > 0 ? space : MAX_LENGTH);
    }
}
