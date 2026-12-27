package com.example.financas.investment.service;

import com.example.financas.investment.repository.InvestmentPositionRepository;
import com.example.financas.investment.repository.InvestmentRecommendationItemRepository;
import com.example.financas.investment.repository.InvestmentRecommendationRepository;
import com.example.financas.investment.repository.InvestorProfileRepository;
import com.example.financas.shared.lifecycle.UserDataEraser;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

/**
 * Purga dos dados de investimento: nada e apagado (soft delete sempre). As linhas ficam sem vinculo com a pessoa e fora de
 * qualquer consulta. Idempotente: depois da primeira vez nao ha mais linha com o usuario.
 */
@Component
public class InvestmentUserDataEraser implements UserDataEraser {

    private final InvestmentPositionRepository positionRepository;
    private final InvestorProfileRepository profileRepository;
    private final InvestmentRecommendationRepository recommendationRepository;
    private final InvestmentRecommendationItemRepository itemRepository;
    private final Clock clock;

    public InvestmentUserDataEraser(InvestmentPositionRepository positionRepository,
                                    InvestorProfileRepository profileRepository,
                                    InvestmentRecommendationRepository recommendationRepository,
                                    InvestmentRecommendationItemRepository itemRepository, Clock clock) {
        this.positionRepository = positionRepository;
        this.profileRepository = profileRepository;
        this.recommendationRepository = recommendationRepository;
        this.itemRepository = itemRepository;
        this.clock = clock;
    }

    @Override
    public void erase(UUID userId) {
        Instant now = Instant.now(clock);
        positionRepository.anonymizeByUserId(userId, now);
        profileRepository.anonymizeByUserId(userId, now);
        itemRepository.anonymizeByUserId(userId, now);
        recommendationRepository.anonymizeByUserId(userId, now);
    }
}
