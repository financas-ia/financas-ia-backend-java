package com.example.financas.pluggy.service;

import com.example.financas.config.db.SystemContext;
import com.example.financas.config.logging.MdcTaskDecorator;
import com.example.financas.pluggy.domain.dto.PluggyWebhookRequest;
import com.example.financas.pluggy.domain.entity.PluggyWebhookEvent;
import com.example.financas.pluggy.domain.entity.WebhookEvent;
import com.example.financas.pluggy.repository.ItemRepository;
import com.example.financas.pluggy.repository.WebhookEventRepository;
import com.example.financas.shared.exception.NotFoundException;
import com.example.financas.shared.exception.dto.BadRequestException;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/**
 * Recepcao do webhook da Pluggy: valida, registra o evento (idempotencia por {@code eventId}) e devolve rapido; a
 * sincronizacao (HTTP na Pluggy) roda em outra thread, fora do request. Nada aqui loga corpo, e-mail ou CPF: so ids
 * tecnicos. Item desconhecido continua 404 (a Pluggy reenvia; o item pode ainda nao ter sido salvo).
 */
@Service
public class PluggyWebhookService {

    private static final Logger log = LoggerFactory.getLogger(PluggyWebhookService.class);

    private final PluggyService pluggyService;
    private final ItemRepository itemRepository;
    private final WebhookEventRepository eventRepository;
    private final Clock clock;
    private final Executor executor;
    private final MeterRegistry meterRegistry;
    private final MdcTaskDecorator mdcDecorator = new MdcTaskDecorator();

    @Autowired
    public PluggyWebhookService(PluggyService pluggyService, ItemRepository itemRepository,
                                WebhookEventRepository eventRepository, Clock clock,
                                MeterRegistry meterRegistry,
                                @Value("${pluggy.webhook.async:true}") boolean async) {
        this(pluggyService, itemRepository, eventRepository, clock, meterRegistry,
                async ? Executors.newVirtualThreadPerTaskExecutor() : Runnable::run);
    }

    PluggyWebhookService(PluggyService pluggyService, ItemRepository itemRepository,
                         WebhookEventRepository eventRepository, Clock clock, MeterRegistry meterRegistry,
                         Executor executor) {
        this.pluggyService = pluggyService;
        this.itemRepository = itemRepository;
        this.eventRepository = eventRepository;
        this.clock = clock;
        this.meterRegistry = meterRegistry;
        this.executor = executor;
    }

    /** Termina o processamento em andamento no shutdown (ate 10 s) para nao deixar eventos presos em PROCESSING. */
    @jakarta.annotation.PreDestroy
    void shutdown() throws InterruptedException {
        if (executor instanceof java.util.concurrent.ExecutorService service) {
            service.shutdown();
            if (!service.awaitTermination(10, java.util.concurrent.TimeUnit.SECONDS)) {
                log.warn("Webhook Pluggy: processamento em andamento interrompido no shutdown");
                service.shutdownNow();
            }
        }
    }

    public void receive(PluggyWebhookRequest request) {
        PluggyWebhookEvent event = PluggyWebhookEvent.parse(request.event()).orElse(null);
        if (event == null) {
            log.info("Webhook Pluggy: evento nao tratado ({}), ignorado", sanitize(request.event()));
            count("other", "rejected");
            return;
        }
        String itemId = request.itemId();
        if (itemId == null || itemId.isBlank()) {
            count(event.name(), "rejected");
            throw new BadRequestException("itemId e obrigatorio");
        }
        boolean known = SystemContext.run("pluggy:webhook-receive",
                () -> itemRepository.findByPluggyItemId(itemId).isPresent());
        if (!known) {
            log.warn("Webhook Pluggy: item desconhecido, evento {}", event);
            count(event.name(), "rejected");
            throw new NotFoundException("Not Found Item");
        }

        String eventId = request.eventId();
        if (eventId != null && !eventId.isBlank()) {
            int registered = SystemContext.run("pluggy:webhook-receive", () -> eventRepository.register(
                    UUID.randomUUID(), eventId, event.name(), itemId, Instant.now(clock)));
            if (registered == 0) {
                log.info("Webhook Pluggy: evento {} duplicado, ignorado", event);
                count(event.name(), "duplicate");
                return;
            }
        } else {
            log.warn("Webhook Pluggy: evento {} sem eventId, processado sem deduplicacao", event);
        }
        count(event.name(), "accepted");
        List<String> transactionIds = request.transactionIds();
        executor.execute(mdcDecorator.decorate(() -> process(event, itemId, eventId, transactionIds)));
    }

    void process(PluggyWebhookEvent event, String itemId, String eventId, List<String> transactionIds) {
        long start = System.nanoTime();
        try {
            processInternal(event, itemId, eventId, transactionIds);
        } finally {
            recordProcessing(event, System.nanoTime() - start);
        }
    }

    private void processInternal(PluggyWebhookEvent event, String itemId, String eventId,
                                 List<String> transactionIds) {
        try {
            if (event == PluggyWebhookEvent.TRANSACTIONS_DELETED) {
                pluggyService.process(event, itemId, transactionIds);
            } else {
                pluggyService.process(event, itemId);
            }
            finish(eventId, WebhookEvent.DONE);
        } catch (RuntimeException e) {
            // O erro e registrado sem corpo/PII; o item fica em ERROR e o evento em FAILED (um reenvio reprocessa).
            log.error("Webhook Pluggy: falha ao processar {} ({})", event, e.getClass().getSimpleName());
            count(event.name(), "failed");
            finish(eventId, WebhookEvent.FAILED);
            if (event == PluggyWebhookEvent.ITEM_UPDATED || event == PluggyWebhookEvent.TRANSACTIONS_CREATED
                    || event == PluggyWebhookEvent.TRANSACTIONS_UPDATED) {
                try {
                    pluggyService.markItemError(itemId);
                } catch (RuntimeException inner) {
                    log.error("Webhook Pluggy: nao foi possivel marcar o item como ERROR ({})",
                            inner.getClass().getSimpleName());
                }
            }
        }
    }

    private void finish(String eventId, String status) {
        if (eventId == null || eventId.isBlank()) {
            return;
        }
        try {
            SystemContext.run("pluggy:webhook-receive", () -> eventRepository.updateStatus(eventId, status, Instant.now(clock)));
        } catch (RuntimeException e) {
            log.error("Webhook Pluggy: nao foi possivel atualizar o estado do evento ({})", e.getClass().getSimpleName());
        }
    }

    /** Metricas nunca derrubam o fluxo; tag event_type de conjunto fechado (enum ou "other"), sem ids nem usuario. */
    private void count(String eventType, String outcome) {
        try {
            meterRegistry.counter("pluggy.webhook.received", "event_type", eventType, "outcome", outcome).increment();
        } catch (RuntimeException e) {
            log.debug("Falha ao registrar metrica do webhook: {}", e.getClass().getSimpleName());
        }
    }

    private void recordProcessing(PluggyWebhookEvent event, long nanos) {
        try {
            Timer.builder("pluggy.webhook.processing").tag("event_type", event.name())
                    .register(meterRegistry).record(nanos, java.util.concurrent.TimeUnit.NANOSECONDS);
        } catch (RuntimeException e) {
            log.debug("Falha ao registrar metrica do webhook: {}", e.getClass().getSimpleName());
        }
    }

    private static String sanitize(String value) {
        String v = value == null ? "" : value.replaceAll("[^A-Za-z0-9_/.-]", "?");
        return v.length() > 50 ? v.substring(0, 50) : v;
    }
}
