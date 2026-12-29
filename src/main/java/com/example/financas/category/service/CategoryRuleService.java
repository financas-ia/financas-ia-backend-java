package com.example.financas.category.service;

import com.example.financas.category.domain.entity.Category;
import com.example.financas.category.domain.entity.CategoryRule;
import com.example.financas.category.repository.CategoryRepository;
import com.example.financas.category.repository.CategoryRuleRepository;
import com.example.financas.pluggy.domain.entity.TransactionType;
import com.example.financas.shared.exception.NotFoundException;
import com.github.f4b6a3.uuid.UuidCreator;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Regras aprendidas de categorizacao (ADR-007): a escolha explicita do usuario vira sugestao por descricao
 * normalizada; so vira automatica com autorizacao propria. Roda na transacao de quem chama; uma falha no aprendizado propaga e desfaz o lancamento (mesma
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
     * Registra a escolha do usuario para a descricao em um lancamento do tipo informado. Categoria que nao e do usuario
     * nem padrao: {@link NotFoundException}. Descricao vaga nao gera nem altera regra.
     * <ul>
     * <li>Regra automatica do mesmo tipo e categoria diferente (inclusive "Outros"): desliga a automacao e marca o
     * conflito, sem trocar a categoria. Outro tipo nao mexe na regra.</li>
     * <li>So sugestao: vale a ultima escolha; diverge de uma sugestao compativel com o tipo, marca o conflito.
     * "Outros" nao ensina.</li>
     * </ul>
     */
    @Transactional
    public void learn(UUID userId, String description, TransactionType type, UUID categoryId) {
        Category category = categoryRepository.findById(categoryId)
                .filter(c -> c.getOwnerId() == null || c.getOwnerId().equals(userId))
                .orElseThrow(() -> new NotFoundException("Categoria nao encontrada."));
        if (isVague(description)) {
            return;
        }
        boolean others = Category.OTHERS_ID.equals(category.getId());
        String key = DescriptionNormalizer.normalize(description);
        Optional<CategoryRule> existing = ruleRepository.lockByUserIdAndDescriptionKey(userId, key);
        if (existing.isEmpty()) {
            if (others || insert(userId, key, category.getId())) {
                return;
            }
            existing = ruleRepository.lockByUserIdAndDescriptionKey(userId, key);
        }
        existing.ifPresent(rule -> register(rule, type, category.getId()));
    }

    /**
     * Desliga a automacao da descricao para o tipo, marcando o conflito. Usado quando o mesmo pedido da categorias
     * diferentes a descricao: nao ha o que aprender, mas a regra automatica deixa de ser confiavel.
     */
    @Transactional
    public void pause(UUID userId, String description, TransactionType type) {
        if (isVague(description)) {
            return;
        }
        ruleRepository.lockByUserIdAndDescriptionKey(userId, DescriptionNormalizer.normalize(description))
                .filter(rule -> rule.getAutoType() == type)
                .ifPresent(this::disable);
    }

    /**
     * Torna a regra da descricao automatica para o tipo, com a categoria informada, e limpa o conflito. Repetir nao
     * duplica. Quem chama valida a transacao, a categoria e a descricao.
     */
    @Transactional
    public CategoryRule authorize(UUID userId, String description, TransactionType type, UUID categoryId) {
        String key = DescriptionNormalizer.normalize(description);
        Optional<CategoryRule> existing = ruleRepository.lockByUserIdAndDescriptionKey(userId, key);
        if (existing.isEmpty()) {
            insert(userId, key, categoryId);
            existing = ruleRepository.lockByUserIdAndDescriptionKey(userId, key);
        }
        CategoryRule rule = existing.orElseThrow(() -> new IllegalStateException("Regra nao gravada."));
        rule.setCategoryId(categoryId);
        rule.setAutoType(type);
        rule.setConflictAt(null);
        rule.setUpdatedAt(Instant.now(clock));
        return rule;
    }

    /** A regra guardada para a descricao, se houver; regra ignorada na leitura (vaga ou "Outros") nao volta. */
    @Transactional(readOnly = true)
    public Optional<CategoryRule> current(UUID userId, String description) {
        if (isVague(description)) {
            return Optional.empty();
        }
        return ruleRepository.findByUserIdAndDescriptionKey(userId, DescriptionNormalizer.normalize(description))
                .filter(rule -> !Category.OTHERS_ID.equals(rule.getCategoryId()));
    }

    /**
     * Como {@link #current}, para varias descricoes ja normalizadas e em uma unica consulta, indexado pela chave. Quem
     * chama deixa de fora as descricoes vagas.
     */
    @Transactional(readOnly = true)
    public Map<String, CategoryRule> currentByKeys(UUID userId, Collection<String> descriptionKeys) {
        if (descriptionKeys.isEmpty()) {
            return Map.of();
        }
        return ruleRepository.findByUserIdAndDescriptionKeyIn(userId, descriptionKeys).stream()
                .filter(rule -> !Category.OTHERS_ID.equals(rule.getCategoryId()))
                .collect(Collectors.toMap(CategoryRule::getDescriptionKey, Function.identity()));
    }

    private boolean insert(UUID userId, String key, UUID categoryId) {
        return ruleRepository.insertIfAbsent(UuidCreator.getTimeOrderedEpoch(), userId, key, categoryId,
                Instant.now(clock)) == 1;
    }

    private void register(CategoryRule rule, TransactionType type, UUID categoryId) {
        boolean same = categoryId.equals(rule.getCategoryId());
        if (rule.getAutoType() != null) {
            if (rule.getAutoType() != type) {
                return;
            }
            if (!same) {
                disable(rule);
                return;
            }
        } else if (Category.OTHERS_ID.equals(categoryId)) {
            return;
        } else if (!same) {
            if (suggests(rule.getCategoryId(), type)) {
                rule.setConflictAt(Instant.now(clock));
            }
            rule.setCategoryId(categoryId);
        }
        rule.setHits(rule.getHits() + 1);
        rule.setUpdatedAt(Instant.now(clock));
    }

    /** A categoria da regra ainda vale como sugestao para o tipo (ativa, diferente de "Outros" e compativel). */
    private boolean suggests(UUID categoryId, TransactionType type) {
        return !Category.OTHERS_ID.equals(categoryId) && categoryRepository.findById(categoryId)
                .filter(Category::isActive)
                .filter(c -> CategoryCandidates.compatible(c, type))
                .isPresent();
    }

    private void disable(CategoryRule rule) {
        rule.setAutoType(null);
        rule.setConflictAt(Instant.now(clock));
        rule.setUpdatedAt(Instant.now(clock));
    }

    private boolean isVague(String description) {
        return classifier.classify(description).filter(CautionReason.VAGUE::equals).isPresent();
    }
}
