package com.example.financas.investment.client;

import java.math.BigDecimal;
import java.time.LocalDate;

public interface MarketQuoteProvider {

    /** {@code false} sem credencial configurada: nenhuma chamada deve ser feita. */
    boolean isEnabled();

    String source();

    /**
     * Uma requisicao por ativo.
     *
     * @throws QuoteSourceBlockedException credencial recusada ou cota esgotada: nao adianta tentar os demais
     * @throws RuntimeException            falha so deste ativo
     */
    Quote quote(String code);

    record Quote(BigDecimal price, LocalDate date) {
    }

    class QuoteSourceBlockedException extends RuntimeException {
        public QuoteSourceBlockedException(int status) {
            super("Fonte de cotacoes recusou a chamada: HTTP " + status);
        }
    }
}
