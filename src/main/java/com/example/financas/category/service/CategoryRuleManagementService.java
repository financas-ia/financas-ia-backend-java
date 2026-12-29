package com.example.financas.category.service;

import com.example.financas.category.domain.dto.AuthorizeCategoryRuleDTO;
import com.example.financas.category.domain.dto.CategoryRuleResponseDTO;
import com.example.financas.category.domain.entity.Category;
import com.example.financas.category.domain.entity.CategoryRule;
import com.example.financas.category.repository.CategoryRepository;
import com.example.financas.category.repository.CategoryRuleRepository;
import com.example.financas.pluggy.domain.entity.TransactionType;
import com.example.financas.pluggy.domain.entity.Transactions;
import com.example.financas.pluggy.repository.TransactionsRepository;
import com.example.financas.pluggy.service.TransactionCategoryRules;
import com.example.financas.shared.exception.NotFoundException;
import com.example.financas.shared.exception.dto.BadRequestException;
import com.example.financas.user.domain.entity.User;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Regras de categorizacao vistas pelo usuario: autorizar a automacao, listar e remover. */
@Service
public class CategoryRuleManagementService {

    private final CategoryRuleService ruleService;
    private final CategoryRuleRepository ruleRepository;
    private final CategoryRepository categoryRepository;
    private final TransactionsRepository transactionsRepository;
    private final DescriptionClassifier classifier;

    public CategoryRuleManagementService(CategoryRuleService ruleService, CategoryRuleRepository ruleRepository,
                                         CategoryRepository categoryRepository,
                                         TransactionsRepository transactionsRepository,
                                         DescriptionClassifier classifier) {
        this.ruleService = ruleService;
        this.ruleRepository = ruleRepository;
        this.categoryRepository = categoryRepository;
        this.transactionsRepository = transactionsRepository;
        this.classifier = classifier;
    }

    /** Autoriza as proximas transacoes iguais (mesma descricao e tipo da informada) a receberem a categoria. */
    @Transactional
    public CategoryRuleResponseDTO authorize(AuthorizeCategoryRuleDTO dto, User user) {
        Transactions transaction = transactionsRepository
                .findByUserIdAndTransactionId(user.getId(), dto.transactionId())
                .orElseThrow(() -> new NotFoundException("Transacao nao encontrada para o usuario."));
        Category category = TransactionCategoryRules.resolveCategory(categoryRepository, dto.categoryId(),
                user.getId());
        if (Category.OTHERS_ID.equals(category.getId())) {
            throw new BadRequestException("Nao e possivel criar regra automatica para \"Outros\".");
        }
        TransactionType type = TransactionCategoryRules.typeOf(transaction);
        TransactionCategoryRules.validateKind(category, type);
        if (transaction.getCardMovement() != null || transaction.isOwnTransfer()) {
            throw new BadRequestException("Pagamento de fatura, estorno e transferencia entre contas proprias "
                    + "nao podem virar regra automatica.");
        }
        classifier.classify(transaction.getDescription()).ifPresent(reason -> {
            throw new BadRequestException(refusal(reason));
        });
        CategoryRule rule = ruleService.authorize(user.getId(), transaction.getDescription(), type, category.getId());
        return new CategoryRuleResponseDTO(rule, category);
    }

    /** Regras do usuario em ordem de descricao; {@code auto} filtra automaticas (true) ou sugestoes (false). */
    @Transactional(readOnly = true)
    public Page<CategoryRuleResponseDTO> list(Boolean auto, Pageable pageable, User user) {
        Pageable ordered = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
                Sort.by("descriptionKey", "id"));
        Page<CategoryRule> page = auto == null ? ruleRepository.findByUserId(user.getId(), ordered)
                : auto ? ruleRepository.findByUserIdAndAutoTypeIsNotNull(user.getId(), ordered)
                : ruleRepository.findByUserIdAndAutoTypeIsNull(user.getId(), ordered);
        Map<UUID, Category> categories = categoryRepository
                .findAllById(page.getContent().stream().map(CategoryRule::getCategoryId).distinct().toList())
                .stream().collect(Collectors.toMap(Category::getId, Function.identity()));
        return page.map(rule -> new CategoryRuleResponseDTO(rule, categories.get(rule.getCategoryId())));
    }

    /** Apaga a automacao e a sugestao; o que ja foi categorizado nao muda. */
    @Transactional
    public void delete(UUID id, User user) {
        if (ruleRepository.deleteByIdAndUserId(id, user.getId()) == 0) {
            throw new NotFoundException("Regra nao encontrada.");
        }
    }

    private static String refusal(CautionReason reason) {
        return switch (reason) {
            case VAGUE -> "Descricao generica demais para uma regra automatica.";
            case TRANSFER -> "Transferencias (PIX, TED, DOC) nao podem virar regra automatica.";
            case MARKETPLACE -> "Intermediadores de compra nao podem virar regra automatica.";
            case CONFLICT -> "Descricao com conflito.";
        };
    }
}
