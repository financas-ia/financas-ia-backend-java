package com.example.financas.pluggy.service;

import com.example.financas.shared.exception.ExternalServiceException;
import com.example.financas.shared.exception.NotFoundException;
import okhttp3.ResponseBody;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import retrofit2.Call;
import retrofit2.Response;

import java.io.IOException;
import java.net.SocketTimeoutException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PluggyCallsTest {

    @SuppressWarnings("unchecked")
    private Call<String> call() {
        return mock(Call.class);
    }

    @Test
    @DisplayName("execute - Sucesso devolve o corpo")
    void execute_success_returnsBody() throws IOException {
        Call<String> call = call();
        when(call.execute()).thenReturn(Response.success("ok"));

        assertEquals("ok", PluggyCalls.execute(call, "op"));
    }

    @Test
    @DisplayName("execute - Timeout vira ExternalServiceException generica")
    void execute_timeout_throwsExternalWithGenericMessage() throws IOException {
        Call<String> call = call();
        when(call.execute()).thenThrow(new SocketTimeoutException("secret-host timeout"));

        ExternalServiceException e = assertThrows(ExternalServiceException.class, () -> PluggyCalls.execute(call, "op"));
        assertEquals(PluggyCalls.UNAVAILABLE_MESSAGE, e.getMessage());
    }

    @Test
    @DisplayName("execute - 5xx nao vaza o corpo da Pluggy")
    void execute_serverError_throwsExternalWithoutBody() throws IOException {
        Call<String> call = call();
        when(call.execute()).thenReturn(Response.error(503, ResponseBody.create(null, "detalhe-interno")));

        ExternalServiceException e = assertThrows(ExternalServiceException.class, () -> PluggyCalls.execute(call, "op"));
        assertFalse(e.getMessage().contains("detalhe-interno"));
    }

    @Test
    @DisplayName("execute - 404 com mensagem vira NotFoundException; sem mensagem vira ExternalServiceException")
    void execute_notFound_mapsOnlyWhenRequested() throws IOException {
        Call<String> call = call();
        when(call.execute()).thenReturn(Response.error(404, ResponseBody.create(null, "x")));

        assertThrows(NotFoundException.class, () -> PluggyCalls.execute(call, "op", "Item nao encontrado"));
        assertThrows(ExternalServiceException.class, () -> PluggyCalls.execute(call, "op"));
    }

    @Test
    @DisplayName("execute - Sucesso sem corpo vira ExternalServiceException")
    void execute_nullBody_throwsExternal() throws IOException {
        Call<String> call = call();
        when(call.execute()).thenReturn(Response.success(null));

        assertThrows(ExternalServiceException.class, () -> PluggyCalls.execute(call, "op"));
    }
}
