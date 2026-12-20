package com.example.financas.pluggy.service;

import com.example.financas.category.domain.entity.Category;
import com.example.financas.category.domain.entity.CategoryKind;
import com.example.financas.category.repository.CategoryRepository;
import com.example.financas.pluggy.domain.dto.CreateTransactionDTO;
import com.example.financas.pluggy.domain.dto.TransactionDetailDTO;
import com.example.financas.pluggy.domain.dto.UpdateTransactionDTO;
import com.example.financas.pluggy.domain.entity.TransactionSource;
import com.example.financas.pluggy.domain.entity.TransactionType;
import com.example.financas.pluggy.domain.entity.Transactions;
import com.example.financas.pluggy.repository.TransactionsRepository;
import com.example.financas.shared.exception.NotFoundException;
import com.example.financas.shared.exception.dto.BadRequestException;
import com.example.financas.user.domain.entity.User;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

/** Lancamentos manuais (criar, editar, excluir, consultar) no modelo unificado (ADR-013). */
@Service
public class TransactionCrudService {

    private static final ZoneId SAO_PAULO = ZoneId.of("America/Sao_Paulo");
    private static final DateTimeFormatter MONTH_YEAR = DateTimeFormatter.ofPattern("MM/yyyy");
    private static final String TX_NOT_FOUND = "Transacao nao encontrada para o usuario.";
    private static final String CATEGORY_NOT_FOUND = "Categoria nao encontrada.";

    private final TransactionsRepository transactionsRepository;
    private final CategoryRepository categoryRepository;
    private final Clock clock;

    public TransactionCrudService(TransactionsRepository transactionsRepository,
                                  CategoryRepository categoryRepository, Clock clock) {
        this.transactionsRepository = transactionsRepository;
        this.categoryRepository = categoryRepository;
        this.clock = clock;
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
        return new TransactionDetailDTO(transactionsRepository.saveAndFlush(t), category.getName());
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
        return new TransactionDetailDTO(transactionsRepository.saveAndFlush(t), category.getName());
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
        return new TransactionDetailDTO(transactionsRepository.saveAndFlush(t), category.getName());
    }

    private Transactions findOwned(UUID id, User user) {
        return transactionsRepository.findByUserIdAndTransactionId(user.getId(), id)
                .orElseThrow(() -> new NotFoundException(TX_NOT_FOUND));
    }

    private TransactionDetailDTO toDetail(Transactions t) {
        String name = categoryRepository.findById(t.getCategoryId()).map(Category::getName).orElse(null);
        return new TransactionDetailDTO(t, name);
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
        BigDecimal value = amount.setScale(2, RoundingMode.HALF_EVEN);
        t.setAmount(type == TransactionType.DEBIT ? value.negate() : value);
        t.setType(type.name());
        t.setDate(date);
        t.setMonthYear(date.atZoneSameInstant(SAO_PAULO).format(MONTH_YEAR));
    }

    private TransactionType typeOf(Transactions t) {
        return t.getAmount().signum() < 0 || "DEBIT".equals(t.getType()) ? TransactionType.DEBIT : TransactionType.CREDIT;
    }
}
