package com.example.financas.category.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class DescriptionNormalizerTest {

    @Test
    void normalize_numerosEPontuacao_saem() {
        assertThat(DescriptionNormalizer.normalize("UBER *TRIP 1234")).isEqualTo("uber trip");
        assertThat(DescriptionNormalizer.normalize("uber trip 9876")).isEqualTo("uber trip");
    }

    @Test
    void normalize_acentosECaixa_saem() {
        assertThat(DescriptionNormalizer.normalize("  PADARIA  São   João ")).isEqualTo("padaria sao joao");
    }

    @Test
    void normalize_datasEIds_saem() {
        assertThat(DescriptionNormalizer.normalize("Compra 12/05/2024 Mercado A1B2C3D4E5")).isEqualTo("compra mercado");
    }

    @Test
    void normalize_digitoCurtoNoNome_permanece() {
        assertThat(DescriptionNormalizer.normalize("7 Eleven")).isEqualTo("7 eleven");
    }

    @Test
    void normalize_vazioOuSoNumeros_devolveVazio() {
        assertThat(DescriptionNormalizer.normalize(null)).isEmpty();
        assertThat(DescriptionNormalizer.normalize("   ")).isEmpty();
        assertThat(DescriptionNormalizer.normalize("1234 *** 5678")).isEmpty();
    }

    @Test
    void normalize_textoLongo_truncaEm200() {
        String longo = "abcdefghi ".repeat(40);
        String out = DescriptionNormalizer.normalize(longo);
        assertThat(out.length()).isLessThanOrEqualTo(200);
        assertThat(out).startsWith("abcdefghi abcdefghi");
        assertThat(out).doesNotEndWith(" ");
    }
}
