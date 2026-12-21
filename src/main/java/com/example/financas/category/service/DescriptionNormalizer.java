package com.example.financas.category.service;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Normaliza a descricao de um lancamento para virar chave de regra: minusculas, sem acentos, sem datas, numeros e
 * ids (sequencias de 2+ digitos e tokens alfanumericos longos com digito), pontuacao vira espaco, espacos colapsados,
 * truncada em {@value #MAX_LENGTH}. Resultado vazio significa "nao ha o que aprender".
 */
public final class DescriptionNormalizer {

    public static final int MAX_LENGTH = 200;

    private static final Pattern ACCENTS = Pattern.compile("\\p{M}+");
    private static final Pattern DIGIT_RUNS = Pattern.compile("\\d{2,}");
    private static final Pattern NON_ALNUM = Pattern.compile("[^a-z0-9]+");
    private static final Pattern HAS_DIGIT = Pattern.compile("\\d");
    private static final int ID_TOKEN_MIN_LENGTH = 6;

    private DescriptionNormalizer() {
    }

    public static String normalize(String description) {
        if (description == null) {
            return "";
        }
        String text = Normalizer.normalize(description, Normalizer.Form.NFD);
        text = ACCENTS.matcher(text).replaceAll("").toLowerCase(Locale.ROOT);
        text = DIGIT_RUNS.matcher(text).replaceAll(" ");
        text = NON_ALNUM.matcher(text).replaceAll(" ");
        StringBuilder out = new StringBuilder();
        for (String token : text.trim().split(" ")) {
            if (token.isEmpty() || (token.length() >= ID_TOKEN_MIN_LENGTH && HAS_DIGIT.matcher(token).find())) {
                continue;
            }
            if (out.length() > 0) {
                out.append(' ');
            }
            out.append(token);
        }
        String result = out.toString();
        return result.length() > MAX_LENGTH ? result.substring(0, MAX_LENGTH).trim() : result;
    }
}
