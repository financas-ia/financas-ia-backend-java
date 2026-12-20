package com.example.financas.pluggy.domain;
import ai.pluggy.client.response.TransactionsResponse;
import retrofit2.Call;
import retrofit2.http.GET;
import retrofit2.http.Query;

import java.util.UUID;

public interface PluggyCustomV2Api {
    /**
     * Uma pagina de transacoes da conta. {@code from} (yyyy-MM-dd) e opcional e limita a data inicial;
     * {@code page} comeca em 1.
     */
    @GET("/v2/transactions")
    Call<TransactionsResponse> getTransactionsV2(
            @Query("accountId") UUID accountId,
            @Query("page") int page,
            @Query("pageSize") int pageSize,
            @Query("from") String from
    );
}
