package com.example.financas.category.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class DescriptionSanitizerTest {

    @Test
    void sanitize_email_naoSobraNemPedacos() {
        String out = DescriptionSanitizer.sanitize("Compra loja joao.silva@gmail.com");
        assertThat(out).isEqualTo("compra loja");
        assertThat(out).doesNotContain("joao", "silva", "gmail");
    }

    @Test
    void sanitize_emailComAcento_naoSobraNemPedacos() {
        String out = DescriptionSanitizer.sanitize("Compra joão.conceição@exemplo.com.br loja");
        assertThat(out).isEqualTo("compra loja");
    }

    @Test
    void sanitize_cpfCnpjTelefoneEUrl_removidos() {
        String out = DescriptionSanitizer.sanitize(
                "Pagto 123.456.789-09 cnpj 12.345.678/0001-90 tel (11) 91234-5678 www.site.com.br/x https://a.b/c mercado");
        assertThat(out).doesNotContainPattern("\\d");
        assertThat(out).doesNotContain("site", "http", "www");
        assertThat(out).contains("mercado");
    }

    @Test
    void sanitize_sequenciaLongaDeDigitosComSeparador_removida() {
        assertThat(DescriptionSanitizer.sanitize("boleto 12345.67890 padaria")).isEqualTo("boleto padaria");
    }

    @Test
    void sanitize_prefixoDeTransferencia_descartaNome() {
        assertThat(DescriptionSanitizer.sanitize("Pix Maria Souza")).isEqualTo("pix");
        assertThat(DescriptionSanitizer.sanitize("TED enviada Joao Pereira")).isEqualTo("ted");
        assertThat(DescriptionSanitizer.sanitize("Transferência para Ana")).isEqualTo("transferencia");
        assertThat(DescriptionSanitizer.sanitize("Pagamento pix Carlos")).isEqualTo("pagamento pix");
    }

    @Test
    void sanitize_nuloOuSoDadoPessoal_vazio() {
        assertThat(DescriptionSanitizer.sanitize(null)).isEmpty();
        assertThat(DescriptionSanitizer.sanitize("a@b.com 123.456.789-09")).isEmpty();
    }

    @Test
    void sanitize_descricaoLonga_cortaEm80NoLimiteDaPalavra() {
        String out = DescriptionSanitizer.sanitize("mercado ".repeat(20));

        assertThat(out).isEqualTo("mercado ".repeat(9) + "mercado");
        assertThat(out.length()).isLessThanOrEqualTo(80);
        assertThat(DescriptionSanitizer.sanitize("a".repeat(120))).hasSize(80);
        assertThat(DescriptionNormalizer.normalize("mercado ".repeat(20)).length()).isGreaterThan(80);
    }
}
