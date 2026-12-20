package com.example.financas.pluggy.service;

import ai.pluggy.client.PluggyApiService;
import ai.pluggy.client.PluggyClient;
import ai.pluggy.client.response.DeleteItemResponse;
import com.example.financas.config.db.SystemContext;
import com.example.financas.pluggy.PluggyPostgresBase;
import com.example.financas.pluggy.repository.WebhookEventRepository;
import okhttp3.MediaType;
import okhttp3.ResponseBody;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import retrofit2.Call;
import retrofit2.Response;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;

/** Idempotencia de eventos do webhook (webhook_event) e job de nova tentativa de desconexao, com RLS real. */
class PluggyWebhookAndDisconnectRetryIT extends PluggyPostgresBase {

    @Autowired
    private WebhookEventRepository eventRepository;
    @Autowired
    private PluggyDisconnectRetryJob job;
    @Autowired
    private PluggyClient pluggyClient;

    @AfterEach
    void clean() {
        owner().update("DELETE FROM webhook_event");
        cleanSeed();
        reset(pluggyClient);
    }

    private int register(String eventId) {
        return SystemContext.run("test:pluggy-it",
                () -> eventRepository.register(UUID.randomUUID(), eventId, "ITEM_UPDATED", "pl-1", Instant.now()));
    }

    private void status(String eventId, String status) {
        SystemContext.run("test:pluggy-it", () -> eventRepository.updateStatus(eventId, status, Instant.now()));
    }

    @Test
    void register_eventoRepetido_naoRegistraDeNovo() {
        String id = "ev-" + UUID.randomUUID();

        assertThat(register(id)).isEqualTo(1);
        assertThat(register(id)).isEqualTo(0);
        status(id, "DONE");
        assertThat(register(id)).isEqualTo(0);
        assertThat(owner().queryForObject("SELECT count(*) FROM webhook_event WHERE event_id = ?", Integer.class, id)).isEqualTo(1);
    }

    @Test
    void register_eventoQueFalhou_podeSerReprocessado() {
        String id = "ev-" + UUID.randomUUID();
        register(id);
        status(id, "FAILED");

        assertThat(register(id)).isEqualTo(1);
        assertThat(owner().queryForObject("SELECT status FROM webhook_event WHERE event_id = ?", String.class, id))
                .isEqualTo("PROCESSING");
    }

    @SuppressWarnings("unchecked")
    private void deleteItemReturns(Response<DeleteItemResponse> response) throws Exception {
        PluggyApiService api = mock(PluggyApiService.class);
        Call<DeleteItemResponse> call = mock(Call.class);
        when(call.execute()).thenReturn(response);
        when(api.deleteItem(anyString())).thenReturn(call);
        when(pluggyClient.service()).thenReturn(api);
    }

    private UUID seedPendingItem() {
        Person person = seedPerson();
        UUID item = owner().queryForObject("SELECT id FROM tb_items WHERE users_id = ?", UUID.class, person.userId());
        owner().update("UPDATE tb_items SET disconnect_pending_at = now(), disconnect_attempts = 1 WHERE id = ?", item);
        return item;
    }

    @Test
    void job_pluggyOk_concluiDesconexaoEInativaContas() throws Exception {
        UUID item = seedPendingItem();
        deleteItemReturns(Response.success(mock(DeleteItemResponse.class)));

        job.run();

        assertThat(owner().queryForObject("SELECT disconnected_at IS NOT NULL AND disconnect_pending_at IS NULL FROM tb_items WHERE id = ?",
                Boolean.class, item)).isTrue();
        assertThat(owner().queryForObject("SELECT count(*) FROM account WHERE item_id = ? AND active", Integer.class, item)).isEqualTo(0);
    }

    @Test
    void job_pluggyFalha_somaTentativaEParaNoLimite() throws Exception {
        UUID item = seedPendingItem();
        deleteItemReturns(Response.error(500, ResponseBody.create("", MediaType.parse("application/json"))));

        for (int i = 0; i < 8; i++) {
            job.run();
        }

        assertThat(owner().queryForObject("SELECT disconnect_attempts FROM tb_items WHERE id = ?", Integer.class, item)).isEqualTo(5);
        assertThat(owner().queryForObject("SELECT disconnected_at IS NULL AND disconnect_pending_at IS NOT NULL FROM tb_items WHERE id = ?",
                Boolean.class, item)).isTrue();
    }
}
