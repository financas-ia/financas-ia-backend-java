package com.example.financas.pluggy.domain;

import ai.pluggy.client.response.Transaction;
import lombok.Getter;
import lombok.Setter;

import java.util.List;

/**
 * Pagina de {@code GET /v2/transactions}. DTO proprio porque o do SDK 1.12.0 so conhece a paginacao por numero.
 * {@code next} e a query string pronta da proxima pagina ({@code ?accountId=...&after=...}), nula na ultima.
 */
@Getter
@Setter
public class PluggyTransactionsPage {

    private List<Transaction> results;
    private String next;
}
