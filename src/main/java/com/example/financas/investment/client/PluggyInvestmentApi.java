package com.example.financas.investment.client;

import retrofit2.Call;
import retrofit2.http.GET;
import retrofit2.http.Query;

public interface PluggyInvestmentApi {

    /** Uma pagina dos investimentos do item; {@code page} comeca em 1. */
    @GET("/investments")
    Call<PluggyInvestment.Page> getInvestments(@Query("itemId") String itemId, @Query("page") int page,
                                               @Query("pageSize") int pageSize);
}
