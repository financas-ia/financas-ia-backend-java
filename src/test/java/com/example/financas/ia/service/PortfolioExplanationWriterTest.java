package com.example.financas.ia.service;

import com.example.financas.ia.service.PortfolioExplanationWriter.Output;
import com.example.financas.ia.service.PortfolioExplanationWriter.Output.Item;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PortfolioExplanationWriterTest {

    private static final String CONTEXT = "O maior emissor representa 80,00% da carteira. Total: R$ 1.000,00. PETR4";

    private static boolean accepted(String text) {
        return !PortfolioExplanationWriter.validate(new Output(List.of(new Item(1, text))), CONTEXT, 1).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Isso significa que 80% do valor depende de um só emissor.",
            "É importante entender que o preço pode aumentar ou diminuir com os juros.",
            "Diversificação é ter investimentos que reagem de formas diferentes.",
            "Na venda antes do vencimento, o valor recebido pode ser menor.",
            "O resgate antecipado pode ter perda."})
    void validate_descriptiveText_isAccepted(String text) {
        assertThat(accepted(text)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Compre mais ações.",
            "Você deveria diversificar a carteira.",
            "Considere ter fundos imobiliários.",
            "O ideal seria ter outras classes.",
            "Recomenda-se ter mais emissores.",
            "Sugerimos olhar outras opções.",
            "Seria melhor reduzir essa posição.",
            "Vale a pena olhar os FIIs.",
            "Diversifique para correr menos risco.",
            "Sua carteira é adequada."})
    void validate_adviceText_isDiscarded(String text) {
        assertThat(accepted(text)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"Rende 120% do CDI.", "São 12 por cento.", "São R$ 500,00.", "São 500 reais.", "É como VALE3.", "É como b3sa3.", " "})
    void validate_outsideContextOrBlank_isDiscarded(String text) {
        assertThat(accepted(text)).isFalse();
    }

    @Test
    void validate_indexOutsideTheList_isDiscarded() {
        var output = new Output(List.of(new Item(0, "a"), new Item(3, "a"), new Item(2, "Texto."), new Item(2, "Outro.")));

        assertThat(PortfolioExplanationWriter.validate(output, CONTEXT, 2)).containsOnlyKeys(1).containsValue("Texto.");
        assertThat(PortfolioExplanationWriter.validate(null, CONTEXT, 2)).isEmpty();
    }

    @Test
    void tickers_indexNamesAndYears_areNotTickers() {
        assertThat(InvestmentTextRules.tickers("IPCA15 de 2026, S&P 500 e CDI")).isEmpty();
        assertThat(InvestmentTextRules.tickers("HGLG11, petr4 e B3SA3.")).containsExactlyInAnyOrder("HGLG11", "PETR4", "B3SA3");
    }
}
