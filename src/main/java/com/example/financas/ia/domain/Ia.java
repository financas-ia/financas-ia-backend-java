package com.example.financas.ia.domain;

import com.example.financas.config.interfaces.UuidV7;
import com.example.financas.user.domain.entity.User;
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

@Entity
@Table(name = "tb_ia", uniqueConstraints = @UniqueConstraint(name = "uk_tb_ia_user_month", columnNames = {"user_id", "month_year"}))
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@EntityListeners(AuditingEntityListener.class)
public class Ia {
    @Id
    @UuidV7
    private UUID id;

    @Column(nullable = false, columnDefinition = "text")
    private String insight;

    /** Mes de referencia, formato "MM/yyyy". */
    @Column(name = "month_year", nullable = false, length = 7)
    private String monthYear;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private IaSource source = IaSource.SCHEDULED;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @CreatedDate
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @LastModifiedDate
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
