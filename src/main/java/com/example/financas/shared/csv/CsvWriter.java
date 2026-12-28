package com.example.financas.shared.csv;

import com.example.financas.shared.money.MoneyUtil;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;

/**
 * CSV para o Excel em portugues: UTF-8 com BOM, separador {@code ;}, virgula decimal e fim de linha CRLF.
 * Todo texto vindo de fora passa por {@link #text(String)}; as demais celulas sao geradas pelo servidor.
 */
public final class CsvWriter {

    private static final char BOM = '\uFEFF';
    private static final String SEPARATOR = ";";
    private static final String LINE_END = "\r\n";
    /** Inicios que a planilha interpreta como formula, inclusive as versoes de largura total. */
    private static final String FORMULA_STARTS = "=+-@\t\r\n\uFF1D\uFF0B\uFF0D\uFF20";

    private final StringBuilder content = new StringBuilder().append(BOM);

    /** Acrescenta uma linha com celulas ja formatadas. */
    public CsvWriter row(String... cells) {
        content.append(String.join(SEPARATOR, cells)).append(LINE_END);
        return this;
    }

    public byte[] toBytes() {
        return content.toString().getBytes(StandardCharsets.UTF_8);
    }

    /**
     * Celula de texto: entre aspas, com aspas internas duplicadas e apostrofo na frente quando o texto puder ser
     * lido como formula. Nulo vira celula vazia.
     */
    public static String text(String value) {
        if (value == null) {
            return "";
        }
        String safe = startsAsFormula(value) ? "'" + value : value;
        return '"' + safe.replace("\"", "\"\"") + '"';
    }

    /** Valor monetario com 2 casas e virgula decimal, sem separador de milhar. */
    public static String money(BigDecimal value) {
        return MoneyUtil.scale(value).toPlainString().replace('.', ',');
    }

    private static boolean startsAsFormula(String value) {
        int first = 0;
        while (first < value.length() && Character.isSpaceChar(value.charAt(first))) {
            first++;
        }
        return first < value.length() && FORMULA_STARTS.indexOf(value.charAt(first)) >= 0;
    }
}
