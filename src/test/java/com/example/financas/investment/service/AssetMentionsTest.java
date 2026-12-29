package com.example.financas.investment.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class AssetMentionsTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            como esta a petrobras | PETR
            PETROBRAS? | PETR
            Petrobrás | PETR
            como está a Vale? | VALE
            Vale | VALE
            o que houve na Vale | VALE
            quero ver ações da Vale | VALE
            vale a pena comprar ações da Vale? | VALE
            como está o Itaú? | ITUB
            e o Itaú Unibanco? | ITUB
            e a Itaúsa? | ITSA
            Banco do Brasil hoje | BBAS
            como vai o magalu | MGLU
            raia drogasil subiu? | RADL
            """)
    void find_knownName_returnsRoot(String question, String root) {
        assertThat(AssetMentions.find(question).roots()).containsExactly(root);
        assertThat(AssetMentions.find(question).codes()).isEmpty();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"vale a pena investir?", "quanto vale minha carteira?", "quanto rende o IPCA15?",
            "vale a pena", "o CDB do Itaú é seguro?", "tenho conta no Santander", "a LCI do Bradesco rende quanto?",
            "Tesouro ou fundo do BTG?", "a poupança do Banco do Brasil", "como está a Oi, a Azul e a Vivo?",
            "o valete da fortaleza"})
    void find_noAsset_isEmpty(String question) {
        assertThat(AssetMentions.find(question).isEmpty()).isTrue();
    }

    @Test
    void find_codeAndNameOfSameCompany_keepsOnlyTheCode() {
        AssetMentions.Mentions mentions = AssetMentions.find("petr4 da petrobras");

        assertThat(mentions.codes()).containsExactly("PETR4");
        assertThat(mentions.roots()).isEmpty();
    }

    @Test
    void find_codesAndNames_keepMessageOrderWithoutRepeating() {
        AssetMentions.Mentions mentions = AssetMentions.find("Ambev, petrobras, HGLG11, b3sa3, petrobras de novo e hglg11");

        assertThat(mentions.codes()).containsExactly("HGLG11", "B3SA3");
        assertThat(mentions.roots()).containsExactly("ABEV", "PETR");
    }

    @Test
    void find_bankCodeWithProductWord_isKept() {
        assertThat(AssetMentions.find("ITUB4 ou CDB?").codes()).containsExactly("ITUB4");
    }
}
