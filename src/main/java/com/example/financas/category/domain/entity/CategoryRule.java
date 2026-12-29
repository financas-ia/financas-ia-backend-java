package com.example.financas.category.domain.entity;

import com.example.financas.config.interfaces.UuidV7;
import com.example.financas.pluggy.domain.entity.TransactionType;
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
 * Regra aprendida: descricao normalizada de um usuario -> categoria escolhida por ele (ADR-007). Com {@code autoType}
 * a regra e automatica para aquele tipo; sem ele e so sugestao. {@code conflictAt} preenchido indica que o usuario
 * divergiu (a automacao fica desligada ate ele autorizar de novo).
 */
@Entity
@Table(name = "category_rule",
    uniqueConstraints = @UniqueConstraint(name = "uk_category_rule_user_description", columnNames = {"user_id", "description_key"}),
    indexes = @Index(name = "idx_category_rule_category_id", columnList = "category_id"))
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@EntityListeners(AuditingEntityListener.class)
public class CategoryRule {

    @Id
    @UuidV7
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "description_key", nullable = false, length = 200)
    private String descriptionKey;

    @Column(name = "category_id", nullable = false)
    private UUID categoryId;

    @Column(nullable = false)
    private int hits = 1;

    @Enumerated(EnumType.STRING)
    @Column(name = "auto_type", length = 10)
    private TransactionType autoType;

    @Column(name = "conflict_at")
    private Instant conflictAt;

    @CreatedDate
    @Column(nullable = false, name = "created_at")
    private Instant createdAt;

    @LastModifiedDate
    @Column(nullable = false, name = "updated_at")
    private Instant updatedAt;
}
