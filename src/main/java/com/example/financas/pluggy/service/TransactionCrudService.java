package com.example.financas.pluggy.service;

import com.example.financas.shared.money.MoneyUtil;
import com.example.financas.category.domain.entity.Category;
import com.example.financas.category.domain.entity.CategoryKind;
import com.example.financas.category.repository.CategoryRepository;
import com.example.financas.category.service.CategoryRuleService;
import com.example.financas.pluggy.domain.dto.CreateTransactionDTO;
import com.example.financas.pluggy.domain.dto.TransactionCountsAs;
import com.example.financas.pluggy.domain.dto.TransactionDetailDTO;
import com.example.financas.pluggy.domain.dto.TransactionListFilterDTO;
import com.example.financas.pluggy.domain.dto.UpdateTransactionDTO;
import com.example.financas.pluggy.domain.entity.TransactionSource;
import com.example.financas.pluggy.domain.entity.TransactionType;
import com.example.financas.pluggy.domain.entity.Transactions;
import com.example.financas.pluggy.repository.TransactionsRepository;
import com.example.financas.pluggy.repository.spec.TransactionSpec;
import com.example.financas.shared.exception.NotFoundException;
import com.example.financas.shared.exception.dto.BadRequestException;
import com.example.financas.user.domain.entity.User;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** Lancamentos manuais (criar, editar, excluir, consultar) no modelo unificado (ADR-013). */
@Service
public class TransactionCrudService {

    private static final ZoneId SAO_PAULO = ZoneId.of("America/Sao_Paulo");
    private static final DateTimeFormatter MONTH_YEAR = DateTimeFormatter.ofPattern("MM/yyyy");
    private static final String TX_NOT_FOUND = "Transacao nao encontrada para o usuario.";
    private static final String CATEGORY_NOT_FOUND = "Categoria nao encontrada.";

    private final TransactionsRepository transactionsRepository;
    private final CategoryRepository categoryRepository;
    private final CategoryRuleService categoryRuleService;
    private final Clock clock;

    public TransactionCrudService(TransactionsRepository transactionsRepository,
                                  CategoryRepository categoryRepository, CategoryRuleService categoryRuleService,
                                  Clock clock) {
        this.transactionsRepository = transactionsRepository;
        this.categoryRepository = categoryRepository;
        this.categoryRuleService = categoryRuleService;
        this.clock = clock;
    }

    /** Listagem unificada (manual e Pluggy) do usuario autenticado; ordenacao e pagina vem do {@code pageable}. */
    @Transactional(readOnly = true)
    public Page<TransactionDetailDTO> list(TransactionListFilterDTO filter, Pageable pageable, User user) {
        if (filter.startDate() != null && filter.endDate() != null && filter.startDate().isAfter(filter.endDate())) {
            throw new BadRequestException("startDate deve ser anterior ou igual a endDate.");
        }
        if (filter.minAmount() != null && filter.maxAmount() != null && filter.minAmount().compareTo(filter.maxAmount()) > 0) {
            throw new BadRequestException("minAmount deve ser menor ou igual a maxAmount.");
        }
        if ((filter.minAmount() != null && filter.minAmount().signum() < 0)
                || (filter.maxAmount() != null && filter.maxAmount().signum() < 0)) {
            throw new BadRequestException("minAmount e maxAmount nao podem ser negativos (faixa sobre o valor absoluto).");
        }
        Set<UUID> categoryIds = filter.categoryId() == null ? Set.of() : new LinkedHashSet<>(filter.categoryId());
        if (!categoryIds.isEmpty()) {
            List<Category> found = categoryRepository.findAllById(categoryIds);
            boolean allVisible = found.size() == categoryIds.size()
                    && found.stream().allMatch(c -> c.getOwnerId() == null || c.getOwnerId().equals(user.getId()));
            if (!allVisible) {
                throw new NotFoundException(CATEGORY_NOT_FOUND);
            }
        }
        OffsetDateTime from = filter.startDate() == null ? null : filter.startDate().atStartOfDay(SAO_PAULO).toOffsetDateTime();
        OffsetDateTime before = filter.endDate() == null ? null : filter.endDate().plusDays(1).atStartOfDay(SAO_PAULO).toOffsetDateTime();

        Specification<Transactions> spec = Specification
                .where(TransactionSpec.hasUserId(user.getId()))
                .and(TransactionSpec.notRemoved())
                .and(TransactionSpec.dateFrom(from))
                .and(TransactionSpec.dateBefore(before))
                .and(TransactionSpec.hasCategoryIdIn(categoryIds))
                .and(TransactionSpec.hasType(filter.type() == null ? null : filter.type().name()))
                .and(TransactionSpec.hasSource(filter.source()))
                .and(TransactionSpec.hasAccountId(filter.accountId()))
                .and(TransactionSpec.hasAbsAmountAtLeast(filter.minAmount()))
                .and(TransactionSpec.hasAbsAmountAtMost(filter.maxAmount()))
                .and(TransactionSpec.descriptionContains(filter.search()));

        Page<Transactions> page = transactionsRepository.findAll(spec, withSafeSort(pageable));
        Set<UUID> ids = page.getContent().stream().map(Transactions::getCategoryId).collect(Collectors.toSet());
        Map<UUID, String> names = ids.isEmpty() ? Map.of() : categoryRepository.findAllById(ids).stream()
                .collect(Collectors.toMap(Category::getId, Category::getName));
        Map<UUID, TransactionCountsAs> countsAs = countsAs(page.getContent());
        return page.map(t -> new TransactionDetailDTO(t, names.get(t.getCategoryId()), countsAs.get(t.getId())));
    }

    private static final Set<String> SORTABLE = Set.of("date", "amount", "description", "id");

    /** Aceita so propriedades da whitelist (senao 400) e garante {@code id desc} como desempate. */
    private Pageable withSafeSort(Pageable pageable) {
        if (pageable.isUnpaged()) {
            return pageable;
        }
        org.springframework.data.domain.Sort sort = pageable.getSort();
        for (org.springframework.data.domain.Sort.Order o : sort) {
            if (!SORTABLE.contains(o.getProperty())) {
                throw new BadRequestException("Ordenacao invalida: " + o.getProperty() + ". Use date, amount, description ou id.");
            }
        }
        if (sort.getOrderFor("id") == null) {
            sort = sort.and(org.springframework.data.domain.Sort.by(org.springframework.data.domain.Sort.Direction.DESC, "id"));
        }
        return org.springframework.data.domain.PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), sort);
    }

    @Transactional(readOnly = true)
    public TransactionDetailDTO findById(UUID id, User user) {
        Transactions t = findOwned(id, user);
        return toDetail(t);
    }

    @Transactional
    public TransactionDetailDTO create(CreateTransactionDTO dto, User user) {
        String description = dto.description().trim();
        if (description.isEmpty()) {
            throw new BadRequestException("A descricao nao pode ser vazia.");
        }
        validateDate(dto.date());
        Category category = resolveCategory(dto.categoryId(), user);
        validateKind(category, dto.type());

        Transactions t = new Transactions();
        t.setSource(TransactionSource.MANUAL);
        t.setUser(user);
        t.setDescription(description);
        apply(t, dto.amount(), dto.type(), dto.date());
        t.setCategoryId(category.getId());
        t.setCategoryOverridden(false);
        Transactions saved = transactionsRepository.saveAndFlush(t);
        // Escolha explicita em lancamento MANUAL ensina a regra (mesma transacao; Pluggy nao ensina).
        categoryRuleService.learn(user.getId(), saved.getDescription(), category.getId());
        return toDetail(saved, category.getName());
    }

    @Transactional
    public TransactionDetailDTO update(UUID id, UpdateTransactionDTO dto, User user) {
        Transactions t = findOwned(id, user);

        if (t.getSource() == TransactionSource.PLUGGY) {
            return updatePluggyCategory(t, dto, user);
        }

        TransactionType type = dto.type() != null ? dto.type() : typeOf(t);
        BigDecimal amount = dto.amount() != null ? dto.amount() : t.getAmount().abs();
        OffsetDateTime date = dto.date() != null ? dto.date() : t.getDate();
        if (dto.date() != null) {
            validateDate(dto.date());
        }
        if (dto.description() != null) {
            String description = dto.description().trim();
            if (description.isEmpty()) {
                throw new BadRequestException("A descricao nao pode ser vazia.");
            }
            t.setDescription(description);
        }

        boolean categoryChanged = dto.categoryId() != null && !dto.categoryId().equals(t.getCategoryId());
        Category category = categoryChanged
                ? resolveCategory(dto.categoryId(), user)
                : categoryRepository.findById(t.getCategoryId()).orElseThrow(() -> new NotFoundException(CATEGORY_NOT_FOUND));
        if (categoryChanged || dto.type() != null) {
            validateKind(category, type);
        }
        apply(t, amount, type, date);
        t.setCategoryId(category.getId());
        Transactions saved = transactionsRepository.saveAndFlush(t);
        if (categoryChanged) {
            categoryRuleService.learn(user.getId(), saved.getDescription(), category.getId());
        }
        return toDetail(saved, category.getName());
    }

    @Transactional
    public void delete(UUID id, User user) {
        Transactions t = findOwned(id, user);
        if (t.getSource() == TransactionSource.PLUGGY) {
            throw new BadRequestException("Transacoes importadas da Pluggy nao podem ser excluidas.");
        }
        transactionsRepository.delete(t);
        transactionsRepository.flush();
    }

    private TransactionDetailDTO updatePluggyCategory(Transactions t, UpdateTransactionDTO dto, User user) {
        if (dto.description() != null || dto.amount() != null || dto.type() != null || dto.date() != null) {
            throw new BadRequestException("Transacoes importadas da Pluggy so permitem trocar a categoria.");
        }
        if (dto.categoryId() == null) {
            throw new BadRequestException("Informe a categoria.");
        }
        Category category = resolveCategory(dto.categoryId(), user);
        validateKind(category, typeOf(t));
        t.setCategoryId(category.getId());
        t.setCategoryOverridden(true);
        return toDetail(transactionsRepository.saveAndFlush(t), category.getName());
    }

    private Transactions findOwned(UUID id, User user) {
        return transactionsRepository.findByUserIdAndTransactionId(user.getId(), id)
                .orElseThrow(() -> new NotFoundException(TX_NOT_FOUND));
    }

    private TransactionDetailDTO toDetail(Transactions t) {
        String name = categoryRepository.findById(t.getCategoryId()).map(Category::getName).orElse(null);
        return toDetail(t, name);
    }

    private TransactionDetailDTO toDetail(Transactions t, String categoryName) {
        return new TransactionDetailDTO(t, categoryName, countsAs(List.of(t)).get(t.getId()));
    }

    /** A regra depende de outros lancamentos (compras do cartao), entao vem do banco, com as mesmas condicoes dos totais. */
    private Map<UUID, TransactionCountsAs> countsAs(List<Transactions> transactions) {
        if (transactions.isEmpty()) {
            return Map.of();
        }
        List<UUID> ids = transactions.stream().map(Transactions::getId).toList();
        Set<UUID> expenses = transactionsRepository.findIdsCountedAsExpense(ids);
        Set<UUID> incomes = transactionsRepository.findIdsCountedAsIncome(ids);
        Map<UUID, TransactionCountsAs> result = new HashMap<>();
        for (UUID id : ids) {
            result.put(id, expenses.contains(id) ? TransactionCountsAs.EXPENSE
                    : incomes.contains(id) ? TransactionCountsAs.INCOME : TransactionCountsAs.NONE);
        }
        return result;
    }

    /** Padrao ou propria e ativa; categoria de outro usuario e tratada como inexistente (404). */
    private Category resolveCategory(UUID categoryId, User user) {
        Category category = categoryRepository.findById(categoryId)
                .filter(c -> c.getOwnerId() == null || c.getOwnerId().equals(user.getId()))
                .orElseThrow(() -> new NotFoundException(CATEGORY_NOT_FOUND));
        if (!category.isActive()) {
            throw new BadRequestException("A categoria esta inativa.");
        }
        return category;
    }

    private void validateKind(Category category, TransactionType type) {
        CategoryKind required = type == TransactionType.CREDIT ? CategoryKind.INCOME : CategoryKind.EXPENSE;
        if (category.getKind() != CategoryKind.BOTH && category.getKind() != required) {
            throw new BadRequestException("A categoria nao e compativel com o tipo do lancamento.");
        }
    }

    /** Ate 1 ano a frente (Q8); passado sem limite. */
    private void validateDate(OffsetDateTime date) {
        OffsetDateTime limit = clock.instant().atZone(SAO_PAULO).plusYears(1).toOffsetDateTime();
        if (date.isAfter(limit)) {
            throw new BadRequestException("A data nao pode ser mais de 1 ano a frente.");
        }
    }

    private void apply(Transactions t, BigDecimal amount, TransactionType type, OffsetDateTime date) {
        BigDecimal value = MoneyUtil.scale(amount);
        t.setAmount(type == TransactionType.DEBIT ? value.negate() : value);
        t.setType(type.name());
        t.setDate(date);
        t.setMonthYear(date.atZoneSameInstant(SAO_PAULO).format(MONTH_YEAR));
    }

    private TransactionType typeOf(Transactions t) {
        return t.getAmount().signum() < 0 || "DEBIT".equals(t.getType()) ? TransactionType.DEBIT : TransactionType.CREDIT;
    }
}
