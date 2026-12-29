package com.example.financas.ia.service;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReviewRequestDetectorTest {

    @ParameterizedTest
    @ValueSource(strings = {
            "vc consegue organizar meus gastos que estão classificados como outros nas categorias corretas?",
            "organize minhas transações em Outros",
            "Organiza os OUTROS pra mim",
            "consegue organizar minhas categorias?",
            "categorize o que está em outros",
            "pode categorizar as transações sem categoria?",
            "recategorize meus gastos de outros",
            "quero classificar o que caiu em outros",
            "classifique minhas compras nas categorias certas",
            "me ajuda a reclassificar os lançamentos em outros",
            "arruma minhas categorias",
            "dá pra arrumar os gastos que estão em outros?",
            "tem como categorizá-los nas categorias corretas?",
            "ORGANIZÁ AS CATEGORIAS",
            "nao sei organizar minhas categorias, me ajuda",
            "não consigo organizar o que ficou em outros",
            "não, organize o que está em outros",
            "meus gastos estão em outros. organiza por favor"
    })
    void asksToReview_organizeRequest_returnsTrue(String message) {
        assertTrue(ReviewRequestDetector.asksToReview(message));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "quanto gastei em Outros?",
            "quais categorias eu mais gasto?",
            "como estão classificados meus gastos?",
            "meus gastos em outros já foram organizados?",
            "organizei minhas categorias ontem",
            "não quero organizar minhas categorias",
            "não quero que você organize os outros",
            "nunca reclassifique minhas categorias",
            "n precisa arrumar as categorias",
            "organize meu orçamento",
            "consegue organizar minhas contas?",
            "quais são as outras formas de economizar?",
            "oi"
    })
    void asksToReview_otherMessage_returnsFalse(String message) {
        assertFalse(ReviewRequestDetector.asksToReview(message));
    }
}
