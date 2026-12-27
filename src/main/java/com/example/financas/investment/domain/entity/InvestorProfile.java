package com.example.financas.investment.domain.entity;

import com.example.financas.config.interfaces.UuidV7;
import com.example.financas.investment.domain.dto.InvestorAnswersDTO;
import com.example.financas.investment.domain.enums.RiskProfile;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** Perfil de risco. Refazer cria outro registro; a purga zera as respostas e o usuario e mantem so o perfil calculado. */
@Entity
@Table(name = "investor_profile")
@Getter
@Setter
@NoArgsConstructor
@EntityListeners(AuditingEntityListener.class)
public class InvestorProfile {

    @Id
    @UuidV7
    private UUID id;

    @Column(name = "user_id")
    private UUID userId;

    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private InvestorAnswersDTO.Objective objective;

    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private InvestorAnswersDTO.Horizon horizon;

    @Enumerated(EnumType.STRING)
    @Column(name = "loss_reaction", length = 20)
    private InvestorAnswersDTO.LossReaction lossReaction;

    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private InvestorAnswersDTO.Experience experience;

    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private InvestorAnswersDTO.Capacity capacity;

    @Column(name = "emergency_reserve")
    private Boolean emergencyReserve;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private RiskProfile profile;

    @Column(name = "valid_until", nullable = false)
    private LocalDate validUntil;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @LastModifiedDate
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
