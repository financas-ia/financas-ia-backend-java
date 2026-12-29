package com.example.financas.category.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class DescriptionClassifierTest {

    private final DescriptionClassifier classifier = new DescriptionClassifier(
            List.of("mercado livre", "mercadolivre", "mercado pago", "amazon", "paypal", "pag", "mp"));

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"PIX enviado", "Pagamento", "Boleto", "Sem descri\u00e7\u00e3o", "Compra no d\u00e9bito",
            "TED recebido 123456", "123456"})
    void classify_semNadaAlemDeGenericas_devolveVague(String description) {
        assertThat(classifier.classify(description)).contains(CautionReason.VAGUE);
    }

    @ParameterizedTest
    @ValueSource(strings = {"PIX ENVIADO MARIA SOUZA", "TED JOAO", "DOC EMPRESA X", "Transf. Ana",
            "Transfer\u00eancia para Carlos", "PIX MERCADO PAGO"})
    void classify_transferencia_devolveTransfer(String description) {
        assertThat(classifier.classify(description)).contains(CautionReason.TRANSFER);
    }

    @ParameterizedTest
    @ValueSource(strings = {"MERCADOLIVRE*LOJA", "Mercado Livre", "AMAZON.COM.BR", "PayPal *Steam", "PAG*JoseSilva",
            "MP *LOJA", "COMPRA AMAZON", "PAGAMENTO MERCADO PAGO", "Compra no debito MP *Loja"})
    void classify_intermediadorNoInicio_devolveMarketplace(String description) {
        assertThat(classifier.classify(description)).contains(CautionReason.MARKETPLACE);
    }

    @ParameterizedTest
    @CsvSource({"CONDOMINIO EDIFICIO SOLAR", "NETFLIX.COM", "SMART FIT ACADEMIA", "MERCADO CENTRAL",
            "LOJA AMAZON", "AMAZONAS PEIXARIA", "PIXAR STORE", "PAGUE MENOS", "MPB SHOWS", "COMPRA PAGUE MENOS"})
    void classify_descricaoComum_semMotivo(String description) {
        assertThat(classifier.classify(description)).isEmpty();
    }

    @Test
    void classify_listaDeIntermediadoresNormalizada_ignoraMaiusculasEPontuacao() {
        DescriptionClassifier custom = new DescriptionClassifier(List.of(" Shopee* ", ""));

        assertThat(custom.classify("SHOPEE *abc")).contains(CautionReason.MARKETPLACE);
        assertThat(custom.classify("outra")).isEmpty();
    }
}
