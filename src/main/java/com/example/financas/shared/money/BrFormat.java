package com.example.financas.shared.money;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Numeros e datas em texto no formato brasileiro. */
public final class BrFormat {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private BrFormat() {
    }

    public static String date(LocalDate date) {
        return date.format(DATE);
    }

    /** Sempre 2 casas, com ponto de milhar: {@code 1.234,50}. */
    public static String number(BigDecimal value) {
        return new DecimalFormat("#,##0.00", DecimalFormatSymbols.getInstance(Locale.of("pt", "BR"))).format(MoneyUtil.scale(value));
    }
}
