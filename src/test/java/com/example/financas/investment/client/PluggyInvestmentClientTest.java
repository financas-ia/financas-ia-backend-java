package com.example.financas.investment.client;

import ai.pluggy.client.PluggyClient;
import com.example.financas.pluggy.service.PluggyApiFactory;
import com.example.financas.shared.exception.ExternalServiceException;
import com.google.gson.Gson;
import okhttp3.MediaType;
import okhttp3.ResponseBody;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import retrofit2.Call;
import retrofit2.Response;

import java.io.IOException;
import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PluggyInvestmentClientTest {

    private final PluggyInvestmentApi api = mock(PluggyInvestmentApi.class);
    private PluggyInvestmentClient client;

    @BeforeEach
    void setUp() {
        PluggyApiFactory factory = mock(PluggyApiFactory.class);
        when(factory.investmentApi()).thenReturn(api);
        client = new PluggyInvestmentClient(mock(PluggyClient.class), factory);
        client.retryBackoffMillis = 1;
    }

    private void page(int number, Response<PluggyInvestment.Page> response) throws IOException {
        @SuppressWarnings("unchecked")
        Call<PluggyInvestment.Page> call = Mockito.mock(Call.class);
        when(call.execute()).thenReturn(response);
        when(api.getInvestments(eq("item"), eq(number), anyInt())).thenReturn(call);
    }

    private static PluggyInvestment.Page json(String body) {
        return new Gson().fromJson(body, PluggyInvestment.Page.class);
    }

    @Test
    void fetchAll_twoPages_returnsAllWithExactAmounts() throws IOException {
        page(1, Response.success(json("{\"totalPages\":2,\"results\":[{\"id\":\"a\",\"balance\":0.1,\"subtype\":\"NOVO_SUBTIPO\"}]}")));
        page(2, Response.success(json("{\"totalPages\":2,\"results\":[{\"id\":\"b\",\"owner\":\"Fulano\",\"amountProfit\":null}]}")));

        var all = client.fetchAll("item");

        assertThat(all).extracting(PluggyInvestment::getId).containsExactly("a", "b");
        assertThat(all.getFirst().getBalance()).isEqualTo(new BigDecimal("0.1"));
        assertThat(all.getFirst().getSubtype()).isEqualTo("NOVO_SUBTIPO");
        assertThat(all.getLast().getAmountProfit()).isNull();
    }

    @Test
    void fetchAll_secondPageFails_abortsEverything() throws IOException {
        page(1, Response.success(json("{\"totalPages\":2,\"results\":[{\"id\":\"a\"}]}")));
        page(2, Response.error(500, ResponseBody.create("{}", MediaType.get("application/json"))));

        assertThatThrownBy(() -> client.fetchAll("item")).isInstanceOf(ExternalServiceException.class);
    }
}
