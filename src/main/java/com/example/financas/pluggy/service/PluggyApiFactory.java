package com.example.financas.pluggy.service;

import ai.pluggy.client.PluggyClient;
import com.example.financas.investment.client.PluggyInvestmentApi;
import com.example.financas.pluggy.domain.PluggyCustomV2Api;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Cria as APIs Retrofit proprias uma unica vez e reutiliza o cliente HTTP (com timeouts) do SDK. */
@Component
public class PluggyApiFactory {

    private final PluggyClient pluggyClient;
    private final String baseUrl;
    private volatile PluggyCustomV2Api api;
    private volatile PluggyInvestmentApi investmentApi;

    public PluggyApiFactory(PluggyClient pluggyClient,
                            @Value("${pluggy.api.base-url:https://api.pluggy.ai/}") String baseUrl) {
        this.pluggyClient = pluggyClient;
        this.baseUrl = baseUrl;
    }

    public PluggyCustomV2Api v2Api() {
        PluggyCustomV2Api current = api;
        if (current == null) {
            synchronized (this) {
                current = api;
                if (current == null) {
                    current = create(PluggyCustomV2Api.class);
                    api = current;
                }
            }
        }
        return current;
    }

    public PluggyInvestmentApi investmentApi() {
        PluggyInvestmentApi current = investmentApi;
        if (current == null) {
            synchronized (this) {
                current = investmentApi;
                if (current == null) {
                    current = create(PluggyInvestmentApi.class);
                    investmentApi = current;
                }
            }
        }
        return current;
    }

    private <T> T create(Class<T> type) {
        return new retrofit2.Retrofit.Builder()
                .baseUrl(baseUrl)
                .client(pluggyClient.getHttpClient())
                .addConverterFactory(retrofit2.converter.gson.GsonConverterFactory.create())
                .build()
                .create(type);
    }
}
