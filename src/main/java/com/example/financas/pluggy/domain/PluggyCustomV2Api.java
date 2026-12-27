package com.example.financas.pluggy.domain;

import retrofit2.Call;
import retrofit2.http.GET;
import retrofit2.http.Query;
import retrofit2.http.Url;

import java.util.UUID;

public interface PluggyCustomV2Api {

    String TRANSACTIONS_PATH = "/v2/transactions";

    /** Primeira pagina de transacoes da conta. {@code dateFrom} (yyyy-MM-dd) e opcional e limita a data inicial. */
    @GET(TRANSACTIONS_PATH)
    Call<PluggyTransactionsPage> getTransactions(@Query("accountId") UUID accountId, @Query("dateFrom") String dateFrom);

    /** Pagina seguinte: {@code pathAndQuery} e {@link #TRANSACTIONS_PATH} seguido do {@code next} recebido, sem alteracao. */
    @GET
    Call<PluggyTransactionsPage> getNextTransactions(@Url String pathAndQuery);
}
