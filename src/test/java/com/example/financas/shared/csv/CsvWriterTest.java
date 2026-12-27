package com.example.financas.shared.csv;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CsvWriterTest {

    @Test
    void toBytes_withoutRows_hasOnlyUtf8Bom() {
        assertThat(new CsvWriter().toBytes()).containsExactly(0xEF, 0xBB, 0xBF);
    }

    @Test
    void row_cells_usesSemicolonAndCrlf() {
        byte[] bytes = new CsvWriter().row("a", "b").row("c", "d").toBytes();

        assertThat(new String(bytes, StandardCharsets.UTF_8)).isEqualTo("\uFEFFa;b\r\nc;d\r\n");
    }

    @Test
    void text_formula_getsApostropheAndDoubledQuotes() {
        assertThat(CsvWriter.text("=HYPERLINK(\"http://x\")")).isEqualTo("\"'=HYPERLINK(\"\"http://x\"\")\"");
    }

    @ParameterizedTest
    @ValueSource(strings = {"=1", "+1", "-1", "@a", "\ta", "\ra", "\na", "   =1", "\u00A0=1", "\u3000@a",
            "\uFF1D1", "\uFF0B1", "\uFF0D1", "\uFF20a"})
    void text_formulaStart_getsApostrophe(String value) {
        assertThat(CsvWriter.text(value)).isEqualTo("\"'" + value + "\"");
    }

    @ParameterizedTest
    @ValueSource(strings = {"Mercado", "Uber - centro", "a=b", "  texto", "", "   "})
    void text_plainValue_isOnlyQuoted(String value) {
        assertThat(CsvWriter.text(value)).isEqualTo("\"" + value + "\"");
    }

    @Test
    void text_null_returnsEmptyCell() {
        assertThat(CsvWriter.text(null)).isEmpty();
    }

    @Test
    void money_usesDecimalCommaWithoutThousandsSeparator() {
        assertThat(CsvWriter.money(new BigDecimal("-10"))).isEqualTo("-10,00");
        assertThat(CsvWriter.money(new BigDecimal("1234567.5"))).isEqualTo("1234567,50");
    }

    @Test
    void row_textWithSeparatorQuoteAndLineBreak_keepsColumnsAndRecords() {
        byte[] bytes = new CsvWriter()
                .row(CsvWriter.text("a;b"), CsvWriter.text("diz \"oi\""), "1,00")
                .row(CsvWriter.text("linha 1\r\nlinha 2"), CsvWriter.text(null), "2,00")
                .toBytes();

        List<List<String>> records = parse(new String(bytes, StandardCharsets.UTF_8).substring(1));

        assertThat(records).containsExactly(
                List.of("a;b", "diz \"oi\"", "1,00"),
                List.of("linha 1\r\nlinha 2", "", "2,00"));
    }

    /** Leitor minimo de CSV (aspas, separador ; e CRLF) para conferir colunas e registros. */
    private static List<List<String>> parse(String csv) {
        List<List<String>> records = new ArrayList<>();
        List<String> cells = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < csv.length(); i++) {
            char current = csv.charAt(i);
            if (quoted) {
                if (current != '"') {
                    cell.append(current);
                } else if (i + 1 < csv.length() && csv.charAt(i + 1) == '"') {
                    cell.append('"');
                    i++;
                } else {
                    quoted = false;
                }
            } else if (current == '"') {
                quoted = true;
            } else if (current == ';') {
                cells.add(cell.toString());
                cell.setLength(0);
            } else if (current == '\r' && i + 1 < csv.length() && csv.charAt(i + 1) == '\n') {
                cells.add(cell.toString());
                cell.setLength(0);
                records.add(cells);
                cells = new ArrayList<>();
                i++;
            } else {
                cell.append(current);
            }
        }
        return records;
    }
}
