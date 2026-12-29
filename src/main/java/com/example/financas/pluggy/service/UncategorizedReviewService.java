package com.example.financas.pluggy.service;

import com.example.financas.category.domain.dto.CategorySuggestionDTO;
import com.example.financas.category.domain.entity.Category;
import com.example.financas.category.domain.entity.CategoryRule;
import com.example.financas.category.service.CategorizationService;
import com.example.financas.category.service.CategoryCandidates;
import com.example.financas.category.service.CategoryRuleService;
import com.example.financas.category.service.CategorySuggestion;
import com.example.financas.category.service.CautionReason;
import com.example.financas.category.service.DescriptionClassifier;
import com.example.financas.category.service.DescriptionNormalizer;
import com.example.financas.pluggy.domain.dto.CategorizationCandidateDTO;
import com.example.financas.pluggy.domain.dto.UncategorizedGroupDTO;
import com.example.financas.pluggy.domain.dto.UncategorizedGroupsDTO;
import com.example.financas.pluggy.domain.dto.UncategorizedSuggestionsDTO;
import com.example.financas.pluggy.domain.entity.TransactionType;
import com.example.financas.pluggy.repository.TransactionsRepository;
import com.example.financas.shared.exception.NotFoundException;
import com.example.financas.user.domain.entity.User;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Revisao em lote de "Outros": grupos de candidatas e sugestoes. So leitura: nada e gravado no banco. */
@Service
public class UncategorizedReviewService {

    static final int MAX_PAGE_SIZE = 30;

    private final TransactionsRepository transactionsRepository;
    private final CategoryRuleService categoryRuleService;
    private final CategoryCandidates categoryCandidates;
    private final CategorizationService categorizationService;
    private final DescriptionClassifier classifier;
    private final TransactionTemplate readTransaction;

    public UncategorizedReviewService(TransactionsRepository transactionsRepository,
                                      CategoryRuleService categoryRuleService,
                                      CategoryCandidates categoryCandidates,
                                      CategorizationService categorizationService,
                                      DescriptionClassifier classifier,
                                      PlatformTransactionManager transactionManager) {
        this.transactionsRepository = transactionsRepository;
        this.categoryRuleService = categoryRuleService;
        this.categoryCandidates = categoryCandidates;
        this.categorizationService = categorizationService;
        this.classifier = classifier;
        this.readTransaction = new TransactionTemplate(transactionManager);
        this.readTransaction.setReadOnly(true);
    }

    /**
     * Grupos do maior para o menor; no empate, o de lancamento mais recente primeiro. O agrupamento segue o criterio
     * de {@link TransactionCategorizationService#findSimilar}: descricao que normaliza para vazio fica sozinha.
     */
    @Transactional(readOnly = true)
    public UncategorizedGroupsDTO groups(Pageable pageable, User user) {
        List<CategorizationCandidateDTO> candidates = transactionsRepository.findCategorizationCandidates(
                user.getId(), Category.OTHERS_ID,
                PageRequest.of(0, TransactionCategorizationService.MAX_CANDIDATES + 1));
        boolean truncated = candidates.size() > TransactionCategorizationService.MAX_CANDIDATES;

        // Candidatas vem da mais recente para a mais antiga; a ordem de insercao e a ordenacao estavel a preservam.
        Map<GroupKey, List<CategorizationCandidateDTO>> groups = new LinkedHashMap<>();
        candidates.stream().limit(TransactionCategorizationService.MAX_CANDIDATES).forEach(c -> {
            String key = DescriptionNormalizer.normalize(c.description());
            groups.computeIfAbsent(new GroupKey(TransactionCategoryRules.typeOf(c.amount(), c.type()), key,
                    key.isEmpty() ? c.id() : null), k -> new ArrayList<>()).add(c);
        });
        List<Map.Entry<GroupKey, List<CategorizationCandidateDTO>>> sorted = new ArrayList<>(groups.entrySet());
        sorted.sort(Comparator.comparingInt(
                (Map.Entry<GroupKey, List<CategorizationCandidateDTO>> e) -> e.getValue().size()).reversed());

        int size = Math.min(pageable.getPageSize(), MAX_PAGE_SIZE);
        int number = pageable.getPageNumber();
        List<Map.Entry<GroupKey, List<CategorizationCandidateDTO>>> page = sorted.stream()
                .skip((long) number * size)
                .limit(size)
                .toList();
        return new UncategorizedGroupsDTO(toGroups(page, user.getId()), number, size, sorted.size(),
                (sorted.size() + size - 1) / size, truncated);
    }

    /** Regras e categorias da pagina sao lidas uma vez so. */
    private List<UncategorizedGroupDTO> toGroups(List<Map.Entry<GroupKey, List<CategorizationCandidateDTO>>> page,
                                                 UUID userId) {
        Map<GroupKey, Optional<CautionReason>> cautions = new LinkedHashMap<>();
        page.forEach(e -> cautions.put(e.getKey(), classifier.classify(e.getValue().get(0).description())));
        Set<String> keys = cautions.entrySet().stream()
                .filter(e -> !e.getValue().equals(Optional.of(CautionReason.VAGUE)))
                .map(e -> e.getKey().description())
                .collect(Collectors.toSet());
        Map<String, CategoryRule> rules = categoryRuleService.currentByKeys(userId, keys);
        Map<UUID, Category> categories = rules.isEmpty() ? Map.of() : categoryCandidates.list(userId, null).stream()
                .collect(Collectors.toMap(Category::getId, Function.identity()));

        return page.stream().map(e -> {
            List<CategorizationCandidateDTO> items = e.getValue();
            CategorizationCandidateDTO sample = items.get(0);
            TransactionType type = e.getKey().type();
            CategoryRule rule = rules.get(e.getKey().description());
            CautionReason caution = cautions.get(e.getKey())
                    .orElseGet(() -> rule != null && rule.getConflictAt() != null ? CautionReason.CONFLICT : null);
            CategorySuggestionDTO suggestion = Optional.ofNullable(rule)
                    .map(r -> categories.get(r.getCategoryId()))
                    .filter(c -> CategoryCandidates.compatible(c, type))
                    .map(c -> new CategorySuggestionDTO(c.getId(), c.getName(), CategorySuggestion.Source.RULE))
                    .orElse(null);
            BigDecimal total = items.stream().map(CategorizationCandidateDTO::amount)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            return new UncategorizedGroupDTO(sample.id(), sample.description(), type, items.size(), total,
                    items.get(items.size() - 1).date(), sample.date(), caution, suggestion);
        }).toList();
    }

    /**
     * Sugestao por amostra, na ordem do pedido e sem repeticao. Amostra que deixou de ser candidata ou tem descricao
     * vaga volta sem sugestao. Nao e transacional: a leitura termina antes de qualquer chamada ao modelo.
     */
    public UncategorizedSuggestionsDTO suggest(List<UUID> sampleTransactionIds, User user) {
        List<UUID> ids = sampleTransactionIds.stream().distinct().toList();
        Map<UUID, CategorizationCandidateDTO> samples = readTransaction.execute(s -> readSamples(user.getId(), ids));

        List<UUID> asked = ids.stream()
                .filter(samples::containsKey)
                .filter(id -> !classifier.classify(samples.get(id).description())
                        .equals(Optional.of(CautionReason.VAGUE)))
                .toList();
        CategorizationService.BatchResult result = categorizationService.suggestBatch(user.getId(), asked.stream()
                .map(samples::get)
                .map(c -> new CategorizationService.Query(c.description(),
                        TransactionCategoryRules.typeOf(c.amount(), c.type())))
                .toList());

        Map<UUID, CategorySuggestionDTO> found = new LinkedHashMap<>();
        for (int i = 0; i < asked.size(); i++) {
            UUID id = asked.get(i);
            result.suggestions().get(i).ifPresent(s -> found.put(id, new CategorySuggestionDTO(s)));
        }
        return new UncategorizedSuggestionsDTO(ids.stream()
                .map(id -> new UncategorizedSuggestionsDTO.Item(id, found.get(id)))
                .toList(), result.aiAvailable());
    }

    /** As amostras que continuam candidatas; id inexistente ou de outro usuario recusa o pedido. */
    private Map<UUID, CategorizationCandidateDTO> readSamples(UUID userId, List<UUID> ids) {
        List<CategorizationCandidateDTO> owned = transactionsRepository.findCategorizationSummaries(userId, ids);
        if (owned.size() != ids.size()) {
            throw new NotFoundException("Transacao nao encontrada para o usuario.");
        }
        Set<UUID> candidates = transactionsRepository.findCategorizationCandidateIds(userId, ids, Category.OTHERS_ID);
        return owned.stream()
                .filter(c -> candidates.contains(c.id()))
                .collect(Collectors.toMap(CategorizationCandidateDTO::id, Function.identity()));
    }

    /** {@code single} separa as descricoes que normalizam para vazio. */
    private record GroupKey(TransactionType type, String description, UUID single) {
    }
}
