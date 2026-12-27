package com.example.financas.investment.domain.dto;

import com.example.financas.investment.domain.entity.InvestorProfile;
import com.example.financas.investment.domain.enums.RiskProfile;

import java.time.Instant;
import java.time.LocalDate;

/** {@code expired}: passou de 12 meses e precisa ser refeito para pedir recomendacao. */
public record InvestorProfileDTO(RiskProfile profile, LocalDate validUntil, boolean expired, InvestorAnswersDTO answers,
                                 Instant createdAt) {

    public InvestorProfileDTO(InvestorProfile p, LocalDate today) {
        this(p.getProfile(), p.getValidUntil(), today.isAfter(p.getValidUntil()),
                new InvestorAnswersDTO(p.getObjective(), p.getHorizon(), p.getLossReaction(), p.getExperience(),
                        p.getCapacity(), p.getEmergencyReserve()), p.getCreatedAt());
    }
}
