package com.example.financas.pluggy.repository;

import com.example.financas.pluggy.domain.entity.WebhookEvent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

/** Uso so em {@code SystemContext}; cada metodo abre a propria transacao (o RLS le o contexto no inicio dela). */
@Repository
public interface WebhookEventRepository extends JpaRepository<WebhookEvent, UUID> {

    /**
     * Registra o evento de forma atomica. Devolve 1 se o evento e novo ou se o anterior falhou (retomado para
     * PROCESSING) e 0 se ja existe em PROCESSING/DONE (duplicado: nao reprocessar).
     */
    @Transactional
    @Modifying
    @Query(value = "INSERT INTO webhook_event (id, event_id, event_type, pluggy_item_id, status, received_at, updated_at) "
            + "VALUES (:id, :eventId, :eventType, :itemId, 'PROCESSING', :now, :now) "
            + "ON CONFLICT (event_id) DO UPDATE SET status = 'PROCESSING', updated_at = :now "
            + "WHERE webhook_event.status = 'FAILED' "
            // Evento preso em PROCESSING (processo caiu antes de finalizar) volta a ser processado apos 10 minutos.
            + "OR (webhook_event.status = 'PROCESSING' AND webhook_event.updated_at < CAST(:now AS timestamptz) - INTERVAL '10 minutes')",
            nativeQuery = true)
    int register(@Param("id") UUID id, @Param("eventId") String eventId, @Param("eventType") String eventType,
                 @Param("itemId") String itemId, @Param("now") Instant now);

    @Transactional
    @Modifying
    @Query("UPDATE WebhookEvent e SET e.status = :status, e.updatedAt = :now WHERE e.eventId = :eventId")
    int updateStatus(@Param("eventId") String eventId, @Param("status") String status, @Param("now") Instant now);
}
