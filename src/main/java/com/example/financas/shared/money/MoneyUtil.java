package com.example.financas.shared.money;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Ponto unico de arredondamento monetario (BRL, escala 2, HALF_UP). Evita {@code setScale}/{@code divide} com
 * escala e modo de arredondamento espalhados pelo codigo.
 */
public final class MoneyUtil {

    public static final int SCALE = 2;
    public static final RoundingMode ROUNDING = RoundingMode.HALF_UP;
    /** Unica moeda suportada. */
    public static final String BRL = "BRL";

    private MoneyUtil() {
    }

    /** Escala para 2 casas (HALF_UP); {@code null} vira {@code 0.00}. */
    public static BigDecimal scale(BigDecimal value) {
        return (value == null ? BigDecimal.ZERO : value).setScale(SCALE, ROUNDING);
    }

    /** Converte via {@link BigDecimal#valueOf(double)} (sem ruido binario); {@code null} vira {@code 0.00}. */
    public static BigDecimal fromDouble(Double value) {
        return value == null ? scale(null) : scale(BigDecimal.valueOf(value));
    }

    /**
     * Divide com escala 2 (HALF_UP). Divisor zero ou nulo lanca {@link ArithmeticException}; dividendo nulo
     * vira zero.
     */
    public static BigDecimal divide(BigDecimal dividend, BigDecimal divisor) {
        if (divisor == null || divisor.signum() == 0) {
            throw new ArithmeticException("Divisao por zero");
        }
        return (dividend == null ? BigDecimal.ZERO : dividend).divide(divisor, SCALE, ROUNDING);
    }

    /** Valores negativos viram zero; resultado com escala 2. */
    public static BigDecimal nonNegative(BigDecimal value) {
        BigDecimal v = scale(value);
        return v.signum() < 0 ? scale(BigDecimal.ZERO) : v;
    }

    /** {@code true} se a moeda for BRL (trim e sem diferenciar maiusculas); nula ou em branco e falso. */
    public static boolean isBrl(String currencyCode) {
        return currencyCode != null && BRL.equalsIgnoreCase(currencyCode.trim());
    }
}
