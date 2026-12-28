package com.example.financas.report.domain.entity;

import com.example.financas.config.interfaces.UuidV7;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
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

/** Fechamento salvo de um mes: um por usuario e mes. {@code revisedAt} nulo se nunca foi revisado. */
@Entity
@Table(name = "expense_report", uniqueConstraints = @UniqueConstraint(
        name = "uk_expense_report_user_month", columnNames = {"user_id", "reference_month"}))
@Getter
@Setter
@NoArgsConstructor
@EntityListeners(AuditingEntityListener.class)
public class ExpenseReport {

    @Id
    @UuidV7
    private UUID id;

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    /** Primeiro dia do mes. */
    @Column(name = "reference_month", nullable = false, updatable = false)
    private LocalDate referenceMonth;

    @Column(name = "total_expenses", nullable = false, precision = 19, scale = 2)
    private BigDecimal totalExpenses;

    @Column(name = "total_income", nullable = false, precision = 19, scale = 2)
    private BigDecimal totalIncome;

    @Column(name = "transfers_total", nullable = false, precision = 19, scale = 2)
    private BigDecimal transfersTotal;

    @Column(name = "investments_total", nullable = false, precision = 19, scale = 2)
    private BigDecimal investmentsTotal;

    @Column(name = "month_budget", precision = 19, scale = 2)
    private BigDecimal monthBudget;

    @Column(name = "rule_version", nullable = false)
    private int ruleVersion;

    @Column(name = "generated_at", nullable = false)
    private Instant generatedAt;

    @Column(name = "revised_at")
    private Instant revisedAt;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @LastModifiedDate
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
