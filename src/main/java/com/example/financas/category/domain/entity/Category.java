package com.example.financas.category.domain.entity;

import com.example.financas.config.interfaces.UuidV7;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.Instant;
import java.util.UUID;

/**
 * Categoria de transacao. {@code ownerId} nulo = padrao do sistema (so muda por migration, legivel por todos);
 * preenchido = categoria do usuario (RLS: so o dono).
 */
@Entity
@Table(name = "category",
    indexes = {
        @Index(name = "idx_category_owner_id", columnList = "owner_id")
    })
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@EntityListeners(AuditingEntityListener.class)
public class Category {

    /** Categoria padrao "Outros" (seed da V11); fallback de qualquer categoria sem correspondencia. */
    public static final UUID OTHERS_ID = UUID.fromString("a0000000-0000-7000-8000-000000000001");

    @Id
    @UuidV7
    private UUID id;

    @Column(name = "owner_id")
    private UUID ownerId;

    @Column(nullable = false, length = 100)
    private String name;

    @Column(length = 50)
    private String icon;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private CategoryKind kind;

    @Column(nullable = false)
    private boolean active = true;

    @CreatedDate
    @Column(nullable = false, name = "created_at")
    private Instant createdAt;

    @LastModifiedDate
    @Column(nullable = false, name = "updated_at")
    private Instant updatedAt;
}
