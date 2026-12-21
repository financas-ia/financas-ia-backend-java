package com.example.financas.pluggy.domain.entity;

import com.example.financas.config.interfaces.UuidV7;
import com.example.financas.user.domain.entity.User;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.UpdateTimestamp;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "budget", uniqueConstraints = @UniqueConstraint(name = "uk_budget_user_month", columnNames = {"users_id", "month_year"}))
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@EntityListeners(AuditingEntityListener.class)
public class Budget {

    @Id
    @UuidV7
    private UUID id;

    @Column(name = "month_budget", nullable = true, precision = 19, scale = 2)
    private BigDecimal monthBudget;

    @Column(name = "month_forecast", nullable = false, precision = 19, scale = 2)
    private BigDecimal monthForecast;

    @Column(name = "month_expenses", nullable = false, precision = 19, scale = 2)
    private BigDecimal monthExpenses;

    @Column(name = "month_year", nullable = false)
    private String monthYear;

    @Column(name = "expected_returns", nullable = false, precision = 19, scale = 2)
    private BigDecimal expectedReturns;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "users_id", nullable = false)
    private User user;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private Instant updatedAt;
}
