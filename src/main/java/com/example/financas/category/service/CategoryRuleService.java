package com.example.financas.category.service;

import com.example.financas.category.domain.entity.Category;
import com.example.financas.category.repository.CategoryRepository;
import com.example.financas.category.repository.CategoryRuleRepository;
import com.example.financas.shared.exception.NotFoundException;
import com.github.f4b6a3.uuid.UuidCreator;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Regras aprendidas de categorizacao (ADR-007, 1a etapa): a escolha explicita do usuario vira regra por descricao
 * normalizada. Roda na transacao de quem chama; uma falha no aprendizado propaga e desfaz o lancamento (mesma
 * transacao, sem estado parcial; um erro de SQL ja abortaria a transacao do Postgres de qualquer forma).
 */
@Service
public class CategoryRuleService {

    private final CategoryRuleRepository ruleRepository;
    private final CategoryRepository categoryRepository;
    private final DescriptionClassifier classifier;
    private final Clock clock;

    public CategoryRuleService(CategoryRuleRepository ruleRepository, CategoryRepository categoryRepository,
                               DescriptionClassifier classifier, Clock clock) {
        this.ruleRepository = ruleRepository;
        this.categoryRepository = categoryRepository;
        this.classifier = classifier;
        this.clock = clock;
    }

    /**
     * Categoria ativa aprendida para a descricao; vazio se nao ha regra, a descricao e vaga ou a categoria foi
     * inativada. Regra antiga com "Outros" ou descricao vaga e ignorada, sem ser apagada.
     */
    @Transactional(readOnly = true)
    public Optional<Category> find(UUID userId, String description) {
        if (isVague(description)) {
            return Optional.empty();
        }
        String key = DescriptionNormalizer.normalize(description);
        return ruleRepository.findByUserIdAndDescriptionKey(userId, key)
                .filter(rule -> !Category.OTHERS_ID.equals(rule.getCategoryId()))
                .flatMap(rule -> categoryRepository.findById(rule.getCategoryId()))
                .filter(Category::isActive);
    }

    /**
     * Aprende (ou atualiza para a ultima escolha) a regra da descricao. Descricao vaga e a categoria "Outros" nao
     * geram nem alteram regra. Categoria que nao e do usuario nem padrao: {@link NotFoundException}.
     */
    @Transactional
    public void learn(UUID userId, String description, UUID categoryId) {
        Category category = categoryRepository.findById(categoryId)
                .filter(c -> c.getOwnerId() == null || c.getOwnerId().equals(userId))
                .orElseThrow(() -> new NotFoundException("Categoria nao encontrada."));
        if (Category.OTHERS_ID.equals(category.getId()) || isVague(description)) {
            return;
        }
        String key = DescriptionNormalizer.normalize(description);
        ruleRepository.upsert(UuidCreator.getTimeOrderedEpoch(), userId, key, category.getId(), Instant.now(clock));
    }

    private boolean isVague(String description) {
        return classifier.classify(description).filter(CautionReason.VAGUE::equals).isPresent();
    }
}
