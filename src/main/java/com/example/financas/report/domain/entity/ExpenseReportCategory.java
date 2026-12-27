package com.example.financas.report.domain.entity;

import com.example.financas.config.interfaces.UuidV7;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.util.UUID;

/** Total de uma categoria no fechamento, com o nome que ela tinha na epoca. */
@Entity
@Table(name = "expense_report_category",
        uniqueConstraints = @UniqueConstraint(name = "uk_expense_report_category",
                columnNames = {"report_id", "kind", "category_id"}),
        indexes = @Index(name = "idx_expense_report_category_user_id", columnList = "user_id"))
@Getter
@Setter
@NoArgsConstructor
public class ExpenseReportCategory {

    @Id
    @UuidV7
    private UUID id;

    @Column(name = "report_id", nullable = false, updatable = false)
    private UUID reportId;

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Column(name = "category_id", nullable = false)
    private UUID categoryId;

    @Column(name = "category_name", nullable = false, length = 100)
    private String categoryName;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private ExpenseReportCategoryKind kind;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal total;
}
