package com.example.financas.ia.service;

import com.example.financas.ia.service.RecommendationWriter.Output;
import com.example.financas.ia.service.RecommendationWriter.Output.Item;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RecommendationWriterTest {

    private static final String CONTEXT = "Total da carteira: R$ 1.000,00\nPETR4 [STOCK]: 80,00%";

    private static boolean accepted(String rationale) {
        return !RecommendationWriter.validate(new Output(List.of(new Item(1, rationale, "Há risco."))), CONTEXT, 1).isEmpty();
    }

    @Test
    void validate_indexOutsideTheList_isDiscarded() {
        var output = new Output(List.of(new Item(0, "a", "b"), new Item(3, "a", "b"), new Item(2, "Diversifica.", "Oscila.")));

        assertThat(RecommendationWriter.validate(output, CONTEXT, 2))
                .containsOnlyKeys(1).containsValue(new RecommendationWriter.Text("Diversifica.", "Oscila."));
    }

    @Test
    void validate_textUsingContextNumbers_isAccepted() {
        assertThat(accepted("Sua carteira de R$ 1.000 tem 80% em PETR4.")).isTrue();
    }

    @Test
    void validate_numberOrTickerOutsideContext_isDiscarded() {
        assertThat(accepted("Rende 120% do CDI.")).isFalse();
        assertThat(accepted("Rende doze, ou 12 por cento.")).isFalse();
        assertThat(accepted("Aplique R$ 500,00.")).isFalse();
        assertThat(accepted("Aplique 500 reais.")).isFalse();
        assertThat(accepted("Prefira VALE3.")).isFalse();
        assertThat(accepted("Prefira b3sa3.")).isFalse();
    }

    @Test
    void validate_blankTextOrMissingOutput_isDiscarded() {
        assertThat(accepted(" ")).isFalse();
        assertThat(accepted(null)).isFalse();
        assertThat(RecommendationWriter.validate(null, CONTEXT, 1)).isEmpty();
    }

    @Test
    void tickers_indexNamesAndYears_areNotTickers() {
        assertThat(InvestmentTextRules.tickers("IPCA15 de 2026, S&P 500 e CDI")).isEmpty();
        assertThat(InvestmentTextRules.tickers("HGLG11, petr4 e B3SA3.")).containsExactlyInAnyOrder("HGLG11", "PETR4", "B3SA3");
    }
}
