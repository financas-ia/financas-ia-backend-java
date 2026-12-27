package com.example.financas.investment.domain.entity;

import com.example.financas.config.interfaces.UuidV7;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Posicao de investimento importada da Pluggy (so BRL). Tipo e subtipo ficam como texto: a Pluggy tem valores que o SDK
 * nao conhece. {@code deletedAt} preenchido: resgatada, sumiu da Pluggy, item desconectado ou conta excluida.
 */
@Entity
@Table(name = "investment_position")
@Getter
@Setter
@NoArgsConstructor
@EntityListeners(AuditingEntityListener.class)
public class InvestmentPosition {

    @Id
    @UuidV7
    private UUID id;

    /** Nulo so depois da purga da conta. */
    @Column(name = "user_id")
    private UUID userId;

    @Column(name = "item_id")
    private UUID itemId;

    @Column(name = "pluggy_investment_id", length = 64, unique = true)
    private String pluggyInvestmentId;

    @Column(nullable = false, length = 40)
    private String type;

    @Column(length = 40)
    private String subtype;

    @Column(length = 60)
    private String code;

    @Column(length = 20)
    private String isin;

    @Column(nullable = false)
    private String name;

    private String issuer;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal balance;

    @Column(name = "amount_original", precision = 19, scale = 2)
    private BigDecimal amountOriginal;

    /** Nulo quando a instituicao nao informa (comum em conectores Open Finance). */
    @Column(name = "amount_profit", precision = 19, scale = 2)
    private BigDecimal amountProfit;

    @Column(precision = 28, scale = 8)
    private BigDecimal quantity;

    @Column(name = "unit_value", precision = 28, scale = 8)
    private BigDecimal unitValue;

    @Column(precision = 19, scale = 6)
    private BigDecimal rate;

    @Column(name = "rate_type", length = 40)
    private String rateType;

    @Column(name = "fixed_annual_rate", precision = 19, scale = 6)
    private BigDecimal fixedAnnualRate;

    @Column(name = "due_date")
    private LocalDate dueDate;

    @Column(name = "reference_date")
    private LocalDate referenceDate;

    @Column(length = 30)
    private String status;

    @Column(name = "synced_at", nullable = false)
    private Instant syncedAt;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @LastModifiedDate
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
