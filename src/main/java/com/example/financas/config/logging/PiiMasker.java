package com.example.financas.config.logging;

import java.util.regex.Pattern;

/**
 * Rede de seguranca contra PII em logs: mascara e-mail, CPF, JWT/Bearer e valores de senha/token/segredo em
 * {@code chave=valor}. A prevencao primaria e nao logar esses dados; isto cobre o que escapar (inclusive mensagens
 * de excecoes de bibliotecas). Texto sem PII sai intacto.
 */
public final class PiiMasker {

    private static final Pattern BEARER = Pattern.compile("(?i)\\bBearer\\s+[^\\s,;\"']+");
    private static final Pattern JWT = Pattern.compile("\\beyJ[A-Za-z0-9_-]*\\.[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]*");
    private static final Pattern SECRET_PAIR = Pattern.compile(
            "(?i)\\b(password|passwd|senha|secret|token|api[_-]?key|authorization)([\"']?\\s*[=:]\\s*[\"']?)(?!\\*\\*\\*)[^\\s,;\"'}]+");
    private static final Pattern EMAIL = Pattern.compile(
            "([\\p{L}\\p{N}._%+-])[\\p{L}\\p{N}._%+-]*@([A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)*\\.[A-Za-z]{2,})");
    private static final Pattern CPF = Pattern.compile("(?<![\\w-])\\d{3}\\.?\\d{3}\\.?\\d{3}-?\\d{2}(?![\\w-])");

    private PiiMasker() {
    }

    public static String mask(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        String out = BEARER.matcher(text).replaceAll("Bearer ***");
        out = JWT.matcher(out).replaceAll("[jwt]");
        out = SECRET_PAIR.matcher(out).replaceAll("$1$2***");
        out = EMAIL.matcher(out).replaceAll("$1***@$2");
        out = CPF.matcher(out).replaceAll("***.***.***-**");
        return out;
    }
}
