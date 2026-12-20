package com.example.financas.pluggy.service;

import ai.pluggy.client.PluggyClient;
import okhttp3.OkHttpClient;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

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
}
