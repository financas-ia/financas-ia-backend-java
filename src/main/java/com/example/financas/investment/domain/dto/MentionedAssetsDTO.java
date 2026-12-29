package com.example.financas.investment.domain.dto;

import com.example.financas.investment.domain.dto.AssetHistoryDTO.Point;
import com.example.financas.investment.domain.dto.AssetHistoryDTO.Status;
import com.example.financas.investment.domain.enums.MarketAssetType;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Ativos citados no chat, com as contas ja feitas. {@code truncated}: havia mais ativos que o limite.
 * {@code fromPreviousQuestion}: a pergunta atual nao cita ativo, e estes sao de uma anterior.
 */
public record MentionedAssetsDTO(List<Asset> assets, boolean truncated, boolean fromPreviousQuestion) {

    public static final MentionedAssetsDTO NONE = new MentionedAssetsDTO(List.of(), false, false);

    /**
     * {@code found} falso: codigo fora do catalogo, e so {@code code} vem preenchido. Preco e variacao nulos: a fonte nao
     * informou. {@code consultedAt} e quando consultamos a fonte, e nao a data do preco.
     */
    public record Asset(String code, boolean found, String name, MarketAssetType type, String sector, BigDecimal price,
                        BigDecimal changePercent, Instant consultedAt, boolean priceOutdated, String source, History history) {

        public static Asset notFound(String code) {
            return new Asset(code, false, null, null, null, null, null, null, false, null, null);
        }
    }

    /** Sem pontos, tudo nulo menos {@code status}. Variacoes em percentual; nulas sem ponto que sirva de base. */
    public record History(Status status, Point first, Point last, BigDecimal periodChange, BigDecimal monthChange, Point min,
                          Point max, boolean outdated, String source) {

        public static History empty(Status status, String source) {
            return new History(status, null, null, null, null, null, null, false, source);
        }
    }
}
