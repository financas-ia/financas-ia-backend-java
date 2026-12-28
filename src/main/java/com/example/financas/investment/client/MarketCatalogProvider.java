package com.example.financas.investment.client;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** Lista de ativos da B3 e historico de precos. Os erros sao os mesmos de {@link MarketQuoteProvider#quote}. */
public interface MarketCatalogProvider {

    /** {@code false} sem credencial configurada: nenhuma chamada deve ser feita. */
    boolean isEnabled();

    String source();

    /** Uma requisicao por pagina, a partir de 1. Item sem codigo ou malformado e ignorado. */
    CatalogPage page(int number);

    /** Fechamentos diarios dos ultimos 3 meses, em ordem de data. Ponto sem data ou sem preco e ignorado. */
    List<PricePoint> history(String code);

    record CatalogPage(List<Listing> items, boolean hasNext) {
    }

    /** Dados como a fonte informa; campo ausente fica nulo. */
    record Listing(String code, String name, String subType, String sector, BigDecimal price, BigDecimal changePercent) {
    }

    record PricePoint(LocalDate date, BigDecimal close) {
    }
}
