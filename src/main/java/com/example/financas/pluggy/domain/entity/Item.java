package com.example.financas.pluggy.domain.entity;

import com.example.financas.config.interfaces.UuidV7;
import com.example.financas.user.domain.entity.User;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "tb_items",
    indexes = {
        @Index(name = "idx_items_users_id", columnList = "users_id")
    })
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@EntityListeners(AuditingEntityListener.class)
public class Item {

    @Id
    @UuidV7
    private UUID id;

    @Column(nullable = false, name = "pluggy_item_id", unique = true)
    private String pluggyItemId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ItemStatus status;

    @Column(nullable = false)
    private String institutionName;

    @Column(nullable = false)
    private String institutionImageUrl;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "users_id", nullable = false)
    private User user;

    /** Ultima sincronizacao concluida; base do filtro {@code dateFrom} da sincronizacao incremental. */
    @Column(name = "last_synced_at")
    private Instant lastSyncedAt;

    /** A proxima sincronizacao ignora {@link #lastSyncedAt} e busca todo o historico (V36, #201). */
    @Column(name = "full_sync_required", nullable = false)
    private boolean fullSyncRequired;

    /** Conector de teste da Pluggy: o cartao vem com sinal e type invertidos (V38, #212). */
    @Column(nullable = false)
    private boolean sandbox;

    @Column(name = "disconnected_at")
    private Instant disconnectedAt;

    /** Desconexao na Pluggy falhou na exclusao de conta; o job tenta de novo ate o limite de tentativas. */
    @Column(name = "disconnect_pending_at")
    private Instant disconnectPendingAt;

    @Column(name = "disconnect_attempts", nullable = false)
    private int disconnectAttempts;
}
