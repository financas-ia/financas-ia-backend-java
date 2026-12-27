package com.example.financas.investment.client;

import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.util.List;

/**
 * Investimento como a API da Pluggy devolve. DTO proprio porque o do SDK 1.12.0 usa {@code Double} e nao conhece todos os
 * subtipos. Nao declara titular, numero nem CNPJ do emissor: sem uso, nao sao lidos nem gravados.
 */
@Getter
@Setter
public class PluggyInvestment {

    private String id;
    private String type;
    private String subtype;
    private String code;
    private String isin;
    private String name;
    private String issuer;
    private String currencyCode;
    private BigDecimal balance;
    private BigDecimal amountOriginal;
    private BigDecimal amountProfit;
    private BigDecimal quantity;
    private BigDecimal value;
    private BigDecimal rate;
    private String rateType;
    private BigDecimal fixedAnnualRate;
    private String dueDate;
    private String date;
    private String status;

    @Getter
    @Setter
    public static class Page {
        private Integer totalPages;
        private List<PluggyInvestment> results;
    }
}
