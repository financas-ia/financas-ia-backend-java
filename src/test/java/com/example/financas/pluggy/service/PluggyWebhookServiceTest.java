package com.example.financas.pluggy.service;

import com.example.financas.pluggy.domain.dto.PluggyWebhookRequest;
import com.example.financas.pluggy.domain.entity.Item;
import com.example.financas.pluggy.domain.entity.PluggyWebhookEvent;
import com.example.financas.pluggy.domain.entity.WebhookEvent;
import com.example.financas.pluggy.repository.ItemRepository;
import com.example.financas.pluggy.repository.WebhookEventRepository;
import com.example.financas.shared.exception.NotFoundException;
import com.example.financas.shared.exception.dto.BadRequestException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class PluggyWebhookServiceTest {

    private PluggyService pluggyService;
    private ItemRepository itemRepository;
    private WebhookEventRepository eventRepository;
    private PluggyWebhookService service;
    private final io.micrometer.core.instrument.simple.SimpleMeterRegistry meters = new io.micrometer.core.instrument.simple.SimpleMeterRegistry();

    @BeforeEach
    void setUp() {
        pluggyService = mock(PluggyService.class);
        itemRepository = mock(ItemRepository.class);
        eventRepository = mock(WebhookEventRepository.class);
        service = new PluggyWebhookService(pluggyService, itemRepository, eventRepository,
                Clock.fixed(Instant.parse("2026-12-20T12:00:00Z"), ZoneOffset.UTC), meters, Runnable::run);
        when(itemRepository.findByPluggyItemId("i-1")).thenReturn(Optional.of(new Item()));
    }

    private static PluggyWebhookRequest request(String eventId, String event, String itemId) {
        return new PluggyWebhookRequest(eventId, event, itemId);
    }

    @Test
    void receive_eventoNovo_registraEProcessa() {
        when(eventRepository.register(any(), eq("e-1"), eq("ITEM_UPDATED"), eq("i-1"), any())).thenReturn(1);

        service.receive(request("e-1", "item/updated", "i-1"));

        verify(pluggyService).process(PluggyWebhookEvent.ITEM_UPDATED, "i-1");
        verify(eventRepository).updateStatus(eq("e-1"), eq(WebhookEvent.DONE), any());
    }

    @Test
    void receive_eventoDuplicado_naoReprocessa() {
        when(eventRepository.register(any(), eq("e-1"), any(), any(), any())).thenReturn(0);

        service.receive(request("e-1", "item/updated", "i-1"));

        verifyNoInteractions(pluggyService);
    }

    @Test
    void receive_eventoDesconhecido_ignoraSemConsultarBanco() {
        service.receive(request("e-1", "connector/status_updated", null));

        verifyNoInteractions(pluggyService, eventRepository, itemRepository);
    }

    @Test
    void receive_itemDesconhecido_lancaNotFoundSemRegistrar() {
        when(itemRepository.findByPluggyItemId("x")).thenReturn(Optional.empty());

        assertThrows(NotFoundException.class, () -> service.receive(request("e-1", "item/updated", "x")));

        verifyNoInteractions(pluggyService, eventRepository);
    }

    @Test
    void receive_semItemId_lanca400() {
        assertThrows(BadRequestException.class, () -> service.receive(request("e-1", "item/updated", " ")));
    }

    @Test
    void receive_falhaNoProcessamento_marcaEventoFailedEItemError() {
        when(eventRepository.register(any(), eq("e-1"), any(), any(), any())).thenReturn(1);
        doThrow(new IllegalStateException("fora")).when(pluggyService).process(PluggyWebhookEvent.ITEM_UPDATED, "i-1");

        service.receive(request("e-1", "ITEM_UPDATED", "i-1"));

        verify(eventRepository).updateStatus(eq("e-1"), eq(WebhookEvent.FAILED), any());
        verify(pluggyService).markItemError("i-1");
    }

    @Test
    void receive_semEventId_processaSemDeduplicar() {
        service.receive(request(null, "item/error", "i-1"));

        verify(pluggyService).process(PluggyWebhookEvent.ITEM_ERROR, "i-1");
        verify(eventRepository, never()).register(any(), any(), any(), any(), any());
    }

    private double received(String eventType, String outcome) {
        return meters.get("pluggy.webhook.received").tag("event_type", eventType).tag("outcome", outcome).counter().count();
    }

    @Test
    void receive_eventoNovo_contaAcceptedERegistraTimer() {
        when(eventRepository.register(any(), eq("e-1"), any(), any(), any())).thenReturn(1);

        service.receive(request("e-1", "item/updated", "i-1"));

        assertEquals(1.0, received("ITEM_UPDATED", "accepted"));
        assertEquals(1, meters.get("pluggy.webhook.processing").timer().count());
    }

    @Test
    void receive_eventoDuplicado_contaDuplicateEProcessaUmaVez() {
        when(eventRepository.register(any(), eq("e-1"), any(), any(), any())).thenReturn(1, 0);

        service.receive(request("e-1", "item/updated", "i-1"));
        service.receive(request("e-1", "item/updated", "i-1"));

        assertEquals(1.0, received("ITEM_UPDATED", "accepted"));
        assertEquals(1.0, received("ITEM_UPDATED", "duplicate"));
        verify(pluggyService, times(1)).process(PluggyWebhookEvent.ITEM_UPDATED, "i-1");
    }

    @Test
    void receive_tipoInesperado_usaTagOtherSemVazarOValor() {
        service.receive(request("e-1", "evento/qualquer-coisa-123", "i-1"));

        assertEquals(1.0, received("other", "rejected"));
        assertTrue(meters.getMeters().stream().flatMap(m -> m.getId().getTags().stream())
                .noneMatch(t -> t.getValue().contains("qualquer")));
    }

    @Test
    void receive_itemDesconhecido_contaRejected() {
        when(itemRepository.findByPluggyItemId("x")).thenReturn(Optional.empty());

        assertThrows(NotFoundException.class, () -> service.receive(request("e-1", "item/updated", "x")));

        assertEquals(1.0, received("ITEM_UPDATED", "rejected"));
    }

    @Test
    void receive_falhaNoProcessamento_contaFailed() {
        when(eventRepository.register(any(), eq("e-1"), any(), any(), any())).thenReturn(1);
        doThrow(new IllegalStateException("fora")).when(pluggyService).process(PluggyWebhookEvent.ITEM_UPDATED, "i-1");

        service.receive(request("e-1", "ITEM_UPDATED", "i-1"));

        assertEquals(1.0, received("ITEM_UPDATED", "failed"));
    }

    @Test
    void receive_processamentoAssincrono_carregaCorrelationIdDaOrigem() {
        java.util.concurrent.atomic.AtomicReference<String> seen = new java.util.concurrent.atomic.AtomicReference<>();
        doAnswer(inv -> {
            seen.set(org.slf4j.MDC.get("correlationId"));
            return null;
        }).when(pluggyService).process(PluggyWebhookEvent.ITEM_UPDATED, "i-1");
        when(eventRepository.register(any(), eq("e-1"), any(), any(), any())).thenReturn(1);
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newSingleThreadExecutor();
        try {
            PluggyWebhookService async = new PluggyWebhookService(pluggyService, itemRepository, eventRepository,
                    Clock.fixed(Instant.parse("2026-12-20T12:00:00Z"), ZoneOffset.UTC), meters, pool);
            org.slf4j.MDC.put("correlationId", "origem-1");
            async.receive(request("e-1", "item/updated", "i-1"));
            pool.shutdown();
            assertTrue(pool.awaitTermination(5, java.util.concurrent.TimeUnit.SECONDS));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            org.slf4j.MDC.remove("correlationId");
        }

        assertEquals("origem-1", seen.get());
    }

    private static PluggyWebhookRequest deletion(String eventId) {
        return new PluggyWebhookRequest(eventId, "transactions/deleted", "i-1", "acc-1", java.util.List.of("t-1"));
    }

    @Test
    void receive_transactionsDeletedRepetido_repassaOsIdsUmaVez() {
        when(eventRepository.register(any(), eq("e-1"), any(), any(), any())).thenReturn(1, 0);

        service.receive(deletion("e-1"));
        service.receive(deletion("e-1"));

        verify(pluggyService, times(1)).process(PluggyWebhookEvent.TRANSACTIONS_DELETED, "i-1",
                java.util.List.of("t-1"));
        verify(eventRepository).updateStatus(eq("e-1"), eq(WebhookEvent.DONE), any());
    }

    @Test
    void receive_transactionsDeletedComFalha_marcaEventoFailedSemMarcarItem() {
        when(eventRepository.register(any(), eq("e-1"), any(), any(), any())).thenReturn(1);
        doThrow(new IllegalStateException("fora")).when(pluggyService)
                .process(PluggyWebhookEvent.TRANSACTIONS_DELETED, "i-1", java.util.List.of("t-1"));

        service.receive(deletion("e-1"));

        verify(eventRepository).updateStatus(eq("e-1"), eq(WebhookEvent.FAILED), any());
        verify(pluggyService, never()).markItemError(any());
    }

    @Test
    void parse_aceitaFormatoDaPluggyEEnum() {
        assertEquals(Optional.of(PluggyWebhookEvent.TRANSACTIONS_DELETED), PluggyWebhookEvent.parse("transactions/deleted"));
        assertEquals(Optional.of(PluggyWebhookEvent.ITEM_LOGIN_SUCCEEDED), PluggyWebhookEvent.parse("ITEM_LOGIN_SUCCEEDED"));
        assertTrue(PluggyWebhookEvent.parse("nada").isEmpty());
    }
}
