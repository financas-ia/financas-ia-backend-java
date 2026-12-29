package com.example.financas.pluggy.domain.entity;

import com.example.financas.category.domain.entity.Category;
import com.example.financas.config.interfaces.UuidV7;
import com.example.financas.user.domain.entity.User;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.DynamicUpdate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Transacao unificada (ADR-013): {@code source = PLUGGY} (importada, com conta e id Pluggy) ou {@code MANUAL}
 * (lancamento do usuario, sem conta). {@code user} e sempre o dono direto.
 */
@Entity
@Table(name = "tb_transactions",
    indexes = {
        @Index(name = "idx_transaction_account_id", columnList = "account_id"),
        @Index(name = "idx_transaction_date", columnList = "date"),
        @Index(name = "idx_transaction_user_date", columnList = "user_id, date"),
        @Index(name = "idx_transaction_user_category", columnList = "user_id, category_id")
    })
// So as colunas alteradas vao no UPDATE: a sincronizacao nao regrava o que nao mudou.
@DynamicUpdate
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@EntityListeners(AuditingEntityListener.class)
public class Transactions {

    @Id
    @UuidV7
    private UUID id;

    @Column
    private String pluggyTransactionsId;

    @Column(nullable = false)
    private String description;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Column(nullable = false)
    private OffsetDateTime date;

    @Column(nullable = false)
    private String monthYear;

    @Column(nullable = false)
    private String type;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private TransactionSource source = TransactionSource.PLUGGY;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "account_id")
    private AccountEntity account;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(name = "category_id", nullable = false)
    private UUID categoryId;

    /** Leitura da categoria; a escrita e feita por {@link #categoryId}. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "category_id", insertable = false, updatable = false,
            foreignKey = @ForeignKey(ConstraintMode.NO_CONSTRAINT))
    private Category categoryRef;

    @Column(nullable = false)
    private boolean categoryOverridden;

    /** Categoria posta por regra automatica do usuario na importacao; a sincronizacao a preserva. */
    @Column(nullable = false)
    private boolean categoryByRule;

    /** Nulo quando o lancamento nao tem classificacao; definido so pela importacao. */
    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private CardMovement cardMovement;

    /** Transferencia entre contas da mesma pessoa: nao e despesa nem receita. Definido so pela importacao. */
    @Column(nullable = false)
    private boolean ownTransfer;

    /** Quando a Pluggy avisou a remocao; preenchido, o lancamento some das consultas. Volta a nulo se for reenviado. */
    @Column
    private Instant removedAt;

    @PrePersist
    void fillDefaults() {
        if (source == null) {
            source = TransactionSource.PLUGGY;
        }
        if (user == null && account != null && account.getItem() != null) {
            user = account.getItem().getUser();
        }
        if (categoryId == null) {
            categoryId = Category.OTHERS_ID;
        }
    }
}
