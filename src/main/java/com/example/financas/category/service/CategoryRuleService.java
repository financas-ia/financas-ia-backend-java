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
    private final Clock clock;

    public CategoryRuleService(CategoryRuleRepository ruleRepository, CategoryRepository categoryRepository, Clock clock) {
        this.ruleRepository = ruleRepository;
        this.categoryRepository = categoryRepository;
        this.clock = clock;
    }

    /** Categoria ativa aprendida para a descricao; vazio se nao ha regra, a descricao normaliza para vazio ou a categoria foi inativada. */
    @Transactional(readOnly = true)
    public Optional<Category> find(UUID userId, String description) {
        String key = DescriptionNormalizer.normalize(description);
        if (key.isEmpty()) {
            return Optional.empty();
        }
        return ruleRepository.findByUserIdAndDescriptionKey(userId, key)
                .flatMap(rule -> categoryRepository.findById(rule.getCategoryId()))
                .filter(Category::isActive);
    }

    /**
     * Aprende (ou atualiza para a ultima escolha) a regra da descricao. Descricao vazia apos normalizar nao gera
     * regra. Categoria que nao e do usuario nem padrao: {@link NotFoundException}.
     */
    @Transactional
    public void learn(UUID userId, String description, UUID categoryId) {
        Category category = categoryRepository.findById(categoryId)
                .filter(c -> c.getOwnerId() == null || c.getOwnerId().equals(userId))
                .orElseThrow(() -> new NotFoundException("Categoria nao encontrada."));
        String key = DescriptionNormalizer.normalize(description);
        if (key.isEmpty()) {
            return;
        }
        ruleRepository.upsert(UuidCreator.getTimeOrderedEpoch(), userId, key, category.getId(), Instant.now(clock));
    }
}
