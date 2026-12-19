package com.example.financas.shared.normalization;

import java.util.Locale;

/** Forma canonica unica de e-mail e CPF (sem estado, sem Spring). */
public final class IdentityNormalizer {

    public static final int EMAIL_MAX_LENGTH = 254;
    private static final String MASKED_UNKNOWN = "***.***.***-**";

    private IdentityNormalizer() {
    }

    /** trim + lowercase (Locale.ROOT). Nulo ou em branco devolve null. */
    public static String normalizeEmail(String email) {
        if (email == null || email.isBlank()) {
            return null;
        }
        return email.trim().toLowerCase(Locale.ROOT);
    }

    /** Remove tudo que nao e digito. Nulo ou em branco devolve null. */
    public static String normalizeCpf(String cpf) {
        if (cpf == null || cpf.isBlank()) {
            return null;
        }
        return cpf.replaceAll("\\D", "");
    }

    /** Aceita CPF com ou sem mascara; exige 11 digitos, nao repetidos e digitos verificadores corretos. */
    public static boolean isValidCpf(String cpf) {
        String digits = normalizeCpf(cpf);
        if (digits == null || !digits.matches("\\d{11}") || digits.chars().distinct().count() == 1) {
            return false;
        }
        return checkDigit(digits, 9) == digits.charAt(9) - '0'
                && checkDigit(digits, 10) == digits.charAt(10) - '0';
    }

    private static int checkDigit(String digits, int length) {
        int sum = 0;
        for (int i = 0; i < length; i++) {
            sum += (digits.charAt(i) - '0') * (length + 1 - i);
        }
        int result = (sum * 10) % 11;
        return result == 10 ? 0 : result;
    }

    /** ***.DDD.DDD-** ; nunca devolve o valor original quando nao tem 11 digitos. */
    public static String maskCpf(String cpf) {
        String digits = normalizeCpf(cpf);
        if (digits == null) {
            return null;
        }
        if (!digits.matches("\\d{11}")) {
            return MASKED_UNKNOWN;
        }
        return "***." + digits.substring(3, 6) + "." + digits.substring(6, 9) + "-**";
    }
}
