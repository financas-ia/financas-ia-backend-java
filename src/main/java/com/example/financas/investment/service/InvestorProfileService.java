package com.example.financas.investment.service;

import com.example.financas.investment.domain.dto.InvestorAnswersDTO;
import com.example.financas.investment.domain.dto.InvestorProfileDTO;
import com.example.financas.investment.domain.entity.InvestorProfile;
import com.example.financas.investment.domain.enums.RiskProfile;
import com.example.financas.investment.repository.InvestorProfileRepository;
import com.example.financas.shared.exception.NotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;

/** Perfil de risco calculado em Java, sem IA e sem ler contas nem transacoes. */
@Service
public class InvestorProfileService {

    static final int VALID_MONTHS = 12;
    private static final int CONSERVATIVE_MAX = 3;
    private static final int MODERATE_MAX = 6;
    private static final ZoneId SAO_PAULO = ZoneId.of("America/Sao_Paulo");

    private final InvestorProfileRepository repository;
    private final Clock clock;

    public InvestorProfileService(InvestorProfileRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public InvestorProfileDTO get(UUID userId) {
        return repository.findByUserIdAndDeletedAtIsNull(userId).map(p -> new InvestorProfileDTO(p, today()))
                .orElseThrow(() -> new NotFoundException("Perfil de investidor não respondido"));
    }

    /** O perfil anterior recebe {@code deletedAt} e so o novo vale. */
    @Transactional
    public InvestorProfileDTO save(UUID userId, InvestorAnswersDTO answers) {
        repository.softDeleteActive(userId, Instant.now(clock));
        InvestorProfile profile = new InvestorProfile();
        profile.setUserId(userId);
        profile.setObjective(answers.objective());
        profile.setHorizon(answers.horizon());
        profile.setLossReaction(answers.lossReaction());
        profile.setExperience(answers.experience());
        profile.setCapacity(answers.capacity());
        profile.setEmergencyReserve(answers.emergencyReserve());
        profile.setProfile(calculate(answers));
        profile.setValidUntil(today().plusMonths(VALID_MONTHS));
        return new InvestorProfileDTO(repository.saveAndFlush(profile), today());
    }

    /**
     * Soma de 0 a 10: ate 3 conservador, ate 6 moderado, acima arrojado. Sem reserva de emergencia ou com prazo curto o
     * perfil fica limitado a conservador, qualquer que seja a soma.
     */
    static RiskProfile calculate(InvestorAnswersDTO a) {
        if (!a.emergencyReserve() || a.horizon() == InvestorAnswersDTO.Horizon.SHORT) {
            return RiskProfile.CONSERVATIVE;
        }
        int score = a.objective().ordinal() + a.horizon().ordinal() + a.lossReaction().ordinal()
                + a.experience().ordinal() + a.capacity().ordinal();
        if (score <= CONSERVATIVE_MAX) {
            return RiskProfile.CONSERVATIVE;
        }
        return score <= MODERATE_MAX ? RiskProfile.MODERATE : RiskProfile.AGGRESSIVE;
    }

    private LocalDate today() {
        return LocalDate.now(clock.withZone(SAO_PAULO));
    }
}
