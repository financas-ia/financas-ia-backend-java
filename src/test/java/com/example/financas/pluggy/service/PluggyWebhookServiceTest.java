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

    @BeforeEach
    void setUp() {
        pluggyService = mock(PluggyService.class);
        itemRepository = mock(ItemRepository.class);
        eventRepository = mock(WebhookEventRepository.class);
        service = new PluggyWebhookService(pluggyService, itemRepository, eventRepository,
                Clock.fixed(Instant.parse("2026-12-20T12:00:00Z"), ZoneOffset.UTC), Runnable::run);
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

    @Test
    void parse_aceitaFormatoDaPluggyEEnum() {
        assertEquals(Optional.of(PluggyWebhookEvent.TRANSACTIONS_DELETED), PluggyWebhookEvent.parse("transactions/deleted"));
        assertEquals(Optional.of(PluggyWebhookEvent.ITEM_LOGIN_SUCCEEDED), PluggyWebhookEvent.parse("ITEM_LOGIN_SUCCEEDED"));
        assertTrue(PluggyWebhookEvent.parse("nada").isEmpty());
    }
}
