package com.example.financas.investment.domain.enums;

import java.util.Locale;
import java.util.Optional;

/** Tipos de ativo do catalogo da B3. Os textos sao fixos, educativos e nao dizem o que fazer. */
public enum MarketAssetType {
    STOCK("Ação: uma pequena parte de uma empresa. Quem tem a ação é sócio da empresa e pode receber parte do lucro, quando ela "
            + "distribui. As units, que reúnem ações da mesma empresa em um só código, também aparecem neste tipo.",
            "O preço sobe e desce todos os dias, conforme os resultados da empresa e o mercado. Não há garantia de lucro nem de "
                    + "receber dividendos, e é possível perder parte ou todo o valor aplicado."),
    REAL_ESTATE_FUND("Fundo que investe em imóveis ou em títulos ligados a eles. Quem tem cotas pode receber parte dos aluguéis e "
            + "juros que o fundo recebe.",
            "O preço da cota sobe e desce, e o rendimento não é garantido: imóveis podem ficar vazios e devedores podem não pagar. "
                    + "Alguns fundos têm poucos negócios por dia, o que pode dificultar a venda."),
    ETF("Fundo negociado na bolsa que, em geral, acompanha um índice, como o Ibovespa. Uma cota representa uma parte de todos os "
            + "ativos do fundo.",
            "O preço acompanha os ativos do fundo e pode cair junto com eles. O fundo cobra taxa de administração, e os que seguem "
                    + "índices do exterior também variam com o câmbio."),
    BDR("Certificado negociado no Brasil que representa ações ou outros ativos do exterior. Quem tem o BDR não é dono direto do "
            + "ativo lá fora.",
            "O preço varia com o ativo no exterior e também com o câmbio. Alguns BDRs têm poucos negócios por dia, o que pode "
                    + "dificultar a venda, e é possível perder parte do valor aplicado.");

    private final String description;
    private final String risks;

    MarketAssetType(String description, String risks) {
        this.description = description;
        this.risks = risks;
    }

    public String description() {
        return description;
    }

    public String risks() {
        return risks;
    }

    /** {@code subType} da brapi. Vazio: tipo que o sistema nao mostra (Fiagro, FIP, FIDC, bonus de subscricao...). */
    public static Optional<MarketAssetType> fromSubType(String subType) {
        if (subType == null) {
            return Optional.empty();
        }
        return switch (subType.trim().toLowerCase(Locale.ROOT)) {
            case "stock", "unit" -> Optional.of(STOCK);
            case "fii" -> Optional.of(REAL_ESTATE_FUND);
            case "etf" -> Optional.of(ETF);
            case "bdr" -> Optional.of(BDR);
            default -> Optional.empty();
        };
    }
}
