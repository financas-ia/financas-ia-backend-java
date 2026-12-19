package com.example.financas.pluggy.domain.entity;

import com.example.financas.config.interfaces.UuidV7;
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
@Table(name = "forecast")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@EntityListeners(AuditingEntityListener.class)
public class Forecast {
    @Id
    @UuidV7
    private UUID id;

    @Column(nullable = false)
    private String type;

    @Column(name = "month_budget", nullable = false)
    private BigDecimal monthBudget;

    @Column(name = "media_average", nullable = false)
    private BigDecimal mediaAverage;

    @Column(name = "month_year", nullable = false)
    private String monthYear;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "budget_id", nullable = false)
    private Budget budget;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private Instant updatedAt;
}
