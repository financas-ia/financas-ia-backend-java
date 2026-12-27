package com.example.financas.pluggy.service;

import ai.pluggy.client.PluggyClient;
import com.example.financas.pluggy.domain.PluggyCustomV2Api;
import com.example.financas.pluggy.domain.PluggyTransactionsPage;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Response;
import okhttp3.ResponseBody;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.*;

class PluggyApiFactoryTest {

    @Test
    @DisplayName("v2Api - Chamado duas vezes, devolve a mesma instancia e cria o Retrofit uma vez")
    void v2Api_calledTwice_reusesInstance() {
        PluggyClient client = mock(PluggyClient.class);
        when(client.getHttpClient()).thenReturn(new OkHttpClient());
        PluggyApiFactory factory = new PluggyApiFactory(client, "https://api.pluggy.ai/");

        assertSame(factory.v2Api(), factory.v2Api());
        verify(client, times(1)).getHttpClient();
    }

    @Test
    @DisplayName("v2Api - Monta as URLs da paginacao por cursor e envia o next sem alterar a codificacao")
    void v2Api_cursorPagination_buildsDocumentedUrls() throws IOException {
        List<HttpUrl> urls = new ArrayList<>();
        String next = "?accountId=a&dateFrom=2026-02-01&after=MjAy%2BNi0%3D";
        OkHttpClient http = new OkHttpClient.Builder().addInterceptor(chain -> {
            urls.add(chain.request().url());
            String body = urls.size() == 1
                    ? "{\"results\":[{\"id\":\"t1\"}],\"next\":\"" + next + "\"}"
                    : "{\"results\":[],\"next\":null}";
            return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                    .body(ResponseBody.create(body, MediaType.get("application/json"))).build();
        }).build();
        PluggyClient client = mock(PluggyClient.class);
        when(client.getHttpClient()).thenReturn(http);
        PluggyCustomV2Api api = new PluggyApiFactory(client, "https://api.pluggy.ai/").v2Api();
        UUID accountId = UUID.randomUUID();

        PluggyTransactionsPage first = api.getTransactions(accountId, "2026-02-01").execute().body();
        PluggyTransactionsPage last = api.getNextTransactions(PluggyCustomV2Api.TRANSACTIONS_PATH + first.getNext())
                .execute().body();
        api.getTransactions(accountId, null).execute();

        assertEquals("t1", first.getResults().get(0).getId());
        assertNull(last.getNext());
        assertEquals(List.of(
                "https://api.pluggy.ai/v2/transactions?accountId=" + accountId + "&dateFrom=2026-02-01",
                "https://api.pluggy.ai/v2/transactions" + next,
                "https://api.pluggy.ai/v2/transactions?accountId=" + accountId), urls.stream().map(HttpUrl::toString).toList());
    }
}
