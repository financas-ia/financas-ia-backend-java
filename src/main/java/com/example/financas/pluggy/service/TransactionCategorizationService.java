package com.example.financas.pluggy.service;

import com.example.financas.category.domain.entity.Category;
import com.example.financas.category.domain.entity.CategoryRule;
import com.example.financas.category.repository.CategoryRepository;
import com.example.financas.category.service.CategoryRuleService;
import com.example.financas.category.service.CautionReason;
import com.example.financas.category.service.DescriptionClassifier;
import com.example.financas.category.service.DescriptionNormalizer;
import com.example.financas.pluggy.domain.dto.AutoApplyDTO;
import com.example.financas.pluggy.domain.dto.CategorizationCandidateDTO;
import com.example.financas.pluggy.domain.dto.CategorizeRequestDTO;
import com.example.financas.pluggy.domain.dto.CategorizeResponseDTO;
import com.example.financas.pluggy.domain.dto.SimilarTransactionDTO;
import com.example.financas.pluggy.domain.dto.SimilarTransactionsResponseDTO;
import com.example.financas.pluggy.domain.entity.TransactionSource;
import com.example.financas.pluggy.domain.entity.TransactionType;
import com.example.financas.pluggy.domain.entity.Transactions;
import com.example.financas.pluggy.repository.TransactionsRepository;
import com.example.financas.shared.exception.NotFoundException;
import com.example.financas.shared.exception.dto.BadRequestException;
import com.example.financas.user.domain.entity.User;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Organiza as transacoes importadas que ficaram em "Outros": acha as iguais e aplica a categoria as escolhidas. */
@Service
public class TransactionCategorizationService {

    static final int MAX_IDS = 500;
    static final int MAX_CANDIDATES = 5000;
    private static final String TX_NOT_FOUND = "Transacao nao encontrada para o usuario.";

    private final TransactionsRepository transactionsRepository;
    private final CategoryRepository categoryRepository;
    private final CategoryRuleService categoryRuleService;
    private final DescriptionClassifier classifier;

    public TransactionCategorizationService(TransactionsRepository transactionsRepository,
                                            CategoryRepository categoryRepository,
                                            CategoryRuleService categoryRuleService,
                                            DescriptionClassifier classifier) {
        this.transactionsRepository = transactionsRepository;
        this.categoryRepository = categoryRepository;
        this.categoryRuleService = categoryRuleService;
        this.classifier = classifier;
    }

    /**
     * Candidatas com a mesma descricao normalizada e o mesmo tipo da transacao informada. Sao analisadas as
     * {@value #MAX_CANDIDATES} candidatas mais recentes; a comparacao e em memoria (nao ha coluna normalizada).
     * Descricao que normaliza para vazio (so numeros) nao tem iguais: no maximo a propria transacao.
     */
    @Transactional(readOnly = true)
    public SimilarTransactionsResponseDTO findSimilar(UUID id, User user) {
        Transactions reference = transactionsRepository.findByUserIdAndTransactionId(user.getId(), id)
                .orElseThrow(() -> new NotFoundException(TX_NOT_FOUND));
        String key = DescriptionNormalizer.normalize(reference.getDescription());
        TransactionType type = TransactionCategoryRules.typeOf(reference);

        List<CategorizationCandidateDTO> candidates = transactionsRepository.findCategorizationCandidates(
                user.getId(), Category.OTHERS_ID, PageRequest.of(0, MAX_CANDIDATES + 1));
        boolean cut = candidates.size() > MAX_CANDIDATES;
        List<CategorizationCandidateDTO> matches = candidates.stream()
                .limit(MAX_CANDIDATES)
                .filter(c -> TransactionCategoryRules.typeOf(c.amount(), c.type()) == type)
                .filter(c -> key.isEmpty() ? c.id().equals(reference.getId())
                        : DescriptionNormalizer.normalize(c.description()).equals(key))
                .toList();

        Optional<CategoryRule> rule = categoryRuleService.current(user.getId(), reference.getDescription());
        CautionReason caution = classifier.classify(reference.getDescription())
                .orElseGet(() -> rule.filter(r -> r.getConflictAt() != null).map(r -> CautionReason.CONFLICT)
                        .orElse(null));
        AutoApplyDTO autoApply = autoApply(reference, caution, rule.orElse(null));
        List<SimilarTransactionDTO> items = matches.stream().limit(MAX_IDS).map(SimilarTransactionDTO::new).toList();
        return new SimilarTransactionsResponseDTO(matches.size(), cut || matches.size() > MAX_IDS,
                caution == null, caution, items, autoApply);
    }

    /**
     * Cartao e transferencia entre contas proprias nao viram regra. Neles o conflito nao e devolvido, porque a
     * autorizacao explicita que ele oferece seria recusada.
     */
    private AutoApplyDTO autoApply(Transactions reference, CautionReason caution, CategoryRule rule) {
        boolean blocked = reference.getCardMovement() != null || reference.isOwnTransfer();
        CautionReason reason = blocked && caution == CautionReason.CONFLICT ? null : caution;
        if (reason == null && reference.isOwnTransfer()) {
            reason = CautionReason.TRANSFER;
        }
        AutoApplyDTO.Rule current = rule == null ? null : new AutoApplyDTO.Rule(rule,
                categoryRepository.findById(rule.getCategoryId()).filter(Category::isActive).isPresent());
        return new AutoApplyDTO(!blocked && reason == null, reason, current);
    }

    /**
     * Aplica as categorias aos ids escolhidos. Valida tudo antes de gravar. As linhas ficam bloqueadas ate o commit,
     * entao o conjunto de candidatas nao muda entre a leitura e o UPDATE, que ainda repete as condicoes.
     */
    @Transactional
    public CategorizeResponseDTO categorize(CategorizeRequestDTO dto, User user) {
        Set<UUID> ids = requestedIds(dto);
        Map<UUID, Transactions> owned = lockOwned(user.getId(), ids);
        for (CategorizeRequestDTO.Assignment assignment : dto.assignments()) {
            Category category = TransactionCategoryRules.resolveCategory(categoryRepository,
                    assignment.categoryId(), user.getId());
            assignment.transactionIds().forEach(id -> TransactionCategoryRules.validateKind(category,
                    TransactionCategoryRules.typeOf(owned.get(id))));
        }

        Set<UUID> candidates = transactionsRepository.findCategorizationCandidateIds(user.getId(), ids,
                Category.OTHERS_ID);
        // Lido antes dos UPDATEs, que limpam o contexto de persistencia.
        Map<UUID, Lesson> lessons = new LinkedHashMap<>();
        for (CategorizeRequestDTO.Assignment assignment : dto.assignments()) {
            for (UUID id : assignment.transactionIds()) {
                if (candidates.contains(id)) {
                    Transactions t = owned.get(id);
                    lessons.put(id, new Lesson(t.getDescription(), DescriptionNormalizer.normalize(t.getDescription()),
                            TransactionCategoryRules.typeOf(t), assignment.categoryId()));
                }
            }
        }

        for (CategorizeRequestDTO.Assignment assignment : dto.assignments()) {
            List<UUID> toApply = assignment.transactionIds().stream().filter(candidates::contains).toList();
            if (!toApply.isEmpty()) {
                transactionsRepository.applyCategoryToCandidates(user.getId(), toApply, assignment.categoryId(),
                        Category.OTHERS_ID);
            }
        }
        // Ordem estavel por chave: dois lotes simultaneos bloqueiam as regras na mesma sequencia, sem deadlock.
        // A ordenacao preserva a ordem do pedido dentro da mesma chave (vale a ultima escolha).
        learn(user.getId(), lessons.values().stream().sorted(Comparator.comparing(Lesson::key)).toList());

        List<UUID> appliedIds = new ArrayList<>(lessons.keySet());
        return new CategorizeResponseDTO(appliedIds.size(), ids.size() - appliedIds.size(), appliedIds);
    }

    /**
     * Desfaz uma aplicacao recente: o que continua na categoria informada, importado e marcado como escolha do usuario
     * volta a "Outros". O resto e contado em skipped. Mesmos limites e bloqueios do {@link #categorize}. Nao toca em
     * regras. A categoria pode ter sido inativada depois da aplicacao.
     */
    @Transactional
    public CategorizeResponseDTO undo(CategorizeRequestDTO dto, User user) {
        Set<UUID> ids = requestedIds(dto);
        Map<UUID, Transactions> owned = lockOwned(user.getId(), ids);
        dto.assignments().forEach(assignment -> categoryRepository.findById(assignment.categoryId())
                .filter(c -> c.getOwnerId() == null || c.getOwnerId().equals(user.getId()))
                .orElseThrow(() -> new NotFoundException("Categoria nao encontrada.")));

        // Separado antes dos UPDATEs, que limpam o contexto de persistencia.
        Map<UUID, List<UUID>> toRevert = new LinkedHashMap<>();
        List<UUID> revertedIds = new ArrayList<>();
        for (CategorizeRequestDTO.Assignment assignment : dto.assignments()) {
            for (UUID id : assignment.transactionIds()) {
                Transactions t = owned.get(id);
                if (t.getSource() == TransactionSource.PLUGGY && t.isCategoryOverridden()
                        && assignment.categoryId().equals(t.getCategoryId())) {
                    toRevert.computeIfAbsent(assignment.categoryId(), c -> new ArrayList<>()).add(id);
                    revertedIds.add(id);
                }
            }
        }
        toRevert.forEach((categoryId, list) -> transactionsRepository.revertToOthers(user.getId(), list, categoryId,
                Category.OTHERS_ID));
        return new CategorizeResponseDTO(revertedIds.size(), ids.size() - revertedIds.size(), revertedIds);
    }

    /** Bloqueia os lancamentos do usuario, em ordem de id; um id que nao e dele recusa o pedido todo. */
    private Map<UUID, Transactions> lockOwned(UUID userId, Set<UUID> ids) {
        Map<UUID, Transactions> owned = transactionsRepository.lockByUserIdAndIds(userId, ids).stream()
                .collect(Collectors.toMap(Transactions::getId, Function.identity()));
        if (owned.size() != ids.size()) {
            throw new NotFoundException(TX_NOT_FOUND);
        }
        return owned;
    }

    /** Ids do pedido, sem repeticao e dentro do limite. */
    private Set<UUID> requestedIds(CategorizeRequestDTO dto) {
        Set<UUID> ids = new LinkedHashSet<>();
        int total = 0;
        for (CategorizeRequestDTO.Assignment assignment : dto.assignments()) {
            total += assignment.transactionIds().size();
            ids.addAll(assignment.transactionIds());
        }
        if (total > MAX_IDS) {
            throw new BadRequestException("Informe no maximo " + MAX_IDS + " transacoes por chamada.");
        }
        if (ids.size() != total) {
            throw new BadRequestException("Ha transacao repetida no pedido.");
        }
        return ids;
    }

    /**
     * Registra uma escolha por descricao, tipo e categoria. Se o mesmo pedido der categorias diferentes a mesma
     * descricao e tipo, essa combinacao nao ensina, mas pausa a regra automatica. Descricao vaga e "Outros" sao
     * tratados pelo {@link CategoryRuleService}.
     */
    private void learn(UUID userId, Iterable<Lesson> lessons) {
        Map<String, Set<UUID>> categories = new LinkedHashMap<>();
        for (Lesson l : lessons) {
            categories.computeIfAbsent(l.type() + "|" + l.key(), k -> new LinkedHashSet<>()).add(l.categoryId());
        }
        Set<String> done = new LinkedHashSet<>();
        for (Lesson l : lessons) {
            String group = l.type() + "|" + l.key();
            if (categories.get(group).size() > 1) {
                if (done.add(group)) {
                    categoryRuleService.pause(userId, l.description(), l.type());
                }
            } else if (done.add(group)) {
                categoryRuleService.learn(userId, l.description(), l.type(), l.categoryId());
            }
        }
    }

    private record Lesson(String description, String key, TransactionType type, UUID categoryId) {
    }
}
