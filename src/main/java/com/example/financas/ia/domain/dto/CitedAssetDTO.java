package com.example.financas.ia.domain.dto;

import com.example.financas.investment.domain.dto.MentionedAssetsDTO;
import com.example.financas.investment.domain.enums.MarketAssetType;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.Instant;

/** Dados de um ativo citado na pergunta, para o aplicativo exibir. Preco em BRL e variacao em percentual. */
public record CitedAssetDTO(
        String code,
        String name,
        MarketAssetType type,
        @Schema(description = "Setor; nulo quando a fonte não informa", nullable = true) String sector,
        @Schema(description = "Preço em BRL; nulo quando a fonte não informa", nullable = true) BigDecimal price,
        @Schema(description = "Variação do dia em percentual (1.44 é 1,44%); nula quando a fonte não informa",
                nullable = true) BigDecimal changePercent,
        @Schema(description = "Quando a fonte foi consultada; ela não informa a data do preço") Instant consultedAt,
        @Schema(description = "A consulta está desatualizada") boolean priceOutdated,
        String source,
        @Schema(description = "Resumo dos fechamentos. Com status PENDING ou UNAVAILABLE, os números vêm nulos. "
                + "Variações em percentual, nulas sem base de cálculo")
        MentionedAssetsDTO.History history) {

    public CitedAssetDTO(MentionedAssetsDTO.Asset asset) {
        this(asset.code(), asset.name(), asset.type(), asset.sector(), asset.price(), asset.changePercent(),
                asset.consultedAt(), asset.priceOutdated(), asset.source(), asset.history());
    }
}
