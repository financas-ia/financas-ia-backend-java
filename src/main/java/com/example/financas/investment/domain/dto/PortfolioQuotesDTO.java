package com.example.financas.investment.domain.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** {@code incomplete}: algum ativo ainda nao tem cotacao ou ela passou de 5 dias. */
public record PortfolioQuotesDTO(List<Quote> quotes, boolean incomplete) {

    /**
     * Preco, data e fonte nulos: cotacao ainda nao obtida. {@code quantity} e {@code marketValue} nulos: a instituicao nao
     * informou a quantidade.
     */
    public record Quote(String code, String name, BigDecimal quantity, BigDecimal price, BigDecimal marketValue,
                        LocalDate quotedAt, String source) {
    }
}
