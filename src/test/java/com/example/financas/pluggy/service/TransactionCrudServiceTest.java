package com.example.financas.pluggy.service;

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
import com.example.financas.shared.exception.NotFoundException;
import com.example.financas.shared.exception.dto.BadRequestException;
import com.example.financas.user.domain.entity.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TransactionCrudServiceTest {

    private static final OffsetDateTime NOW = OffsetDateTime.parse("2026-12-20T12:00:00Z");

    private TransactionsRepository transactionsRepository;
    private CategoryRepository categoryRepository;
    private CategoryRuleService ruleService;
    private TransactionCrudService service;
    private User user;
    private Category food;

    @BeforeEach
    void setup() {
        transactionsRepository = mock(TransactionsRepository.class);
        categoryRepository = mock(CategoryRepository.class);
        ruleService = mock(CategoryRuleService.class);
        service = new TransactionCrudService(transactionsRepository, categoryRepository, ruleService,
                Clock.fixed(NOW.toInstant(), ZoneOffset.UTC));
        user = new User();
        user.setId(UUID.randomUUID());
        food = category(null, CategoryKind.EXPENSE, true);
        when(transactionsRepository.saveAndFlush(any(Transactions.class))).thenAnswer(i -> i.getArgument(0));
    }

    private Category category(UUID owner, CategoryKind kind, boolean active) {
        Category c = new Category();
        c.setId(UUID.randomUUID());
        c.setOwnerId(owner);
        c.setName("Cat");
        c.setKind(kind);
        c.setActive(active);
        when(categoryRepository.findById(c.getId())).thenReturn(Optional.of(c));
        return c;
    }

    private CreateTransactionDTO create(String amount, TransactionType type, OffsetDateTime date, UUID cat) {
        return new CreateTransactionDTO("Mercado", new BigDecimal(amount), type, date, cat);
    }

    private Transactions existing(TransactionSource source, String amount, UUID cat) {
        Transactions t = new Transactions();
        t.setId(UUID.randomUUID());
        t.setSource(source);
        t.setDescription("Orig");
        t.setAmount(new BigDecimal(amount));
        t.setType(new BigDecimal(amount).signum() < 0 ? "DEBIT" : "CREDIT");
        t.setDate(NOW);
        t.setMonthYear("12/2026");
        t.setCategoryId(cat);
        t.setUser(user);
        when(transactionsRepository.findByUserIdAndTransactionId(user.getId(), t.getId())).thenReturn(Optional.of(t));
        when(transactionsRepository.findByUserIdAndTransactionIdForUpdate(user.getId(), t.getId()))
                .thenReturn(Optional.of(t));
        return t;
    }

    @Test
    void create_debito_gravaValorNegativoManualEMonthYearDeSaoPaulo() {
        OffsetDateTime date = OffsetDateTime.parse("2026-12-01T01:00:00Z"); // 30/11 22h em Sao Paulo
        TransactionDetailDTO out = service.create(create("10.5", TransactionType.DEBIT, date, food.getId()), user);

        assertThat(out.amount()).isEqualByComparingTo("-10.50");
        assertThat(out.source()).isEqualTo(TransactionSource.MANUAL);
        assertThat(out.monthYear()).isEqualTo("11/2026");
        assertThat(out.type()).isEqualTo("DEBIT");
        ArgumentCaptor<Transactions> cap = ArgumentCaptor.forClass(Transactions.class);
        verify(transactionsRepository).saveAndFlush(cap.capture());
        assertThat(cap.getValue().getUser()).isSameAs(user);
        assertThat(cap.getValue().getAccount()).isNull();
    }

    @Test
    void create_credito_gravaValorPositivo() {
        Category income = category(user.getId(), CategoryKind.INCOME, true);
        assertThat(service.create(create("100", TransactionType.CREDIT, NOW, income.getId()), user).amount())
                .isEqualByComparingTo("100.00");
    }

    @Test
    void create_dataExatamenteUmAnoAFrente_aceita() {
        service.create(create("1", TransactionType.DEBIT, NOW.plusYears(1), food.getId()), user);
    }

    @Test
    void create_dataAlemDeUmAno_lancaBadRequest() {
        assertThatThrownBy(() -> service.create(create("1", TransactionType.DEBIT, NOW.plusYears(1).plusSeconds(1), food.getId()), user))
                .isInstanceOf(BadRequestException.class);
        verify(transactionsRepository, never()).saveAndFlush(any());
    }

    @Test
    void create_dataNoPassadoDistante_aceita() {
        service.create(create("1", TransactionType.DEBIT, NOW.minusYears(20), food.getId()), user);
    }

    @Test
    void create_categoriaDeOutroUsuario_lancaNotFound() {
        Category other = category(UUID.randomUUID(), CategoryKind.EXPENSE, true);
        assertThatThrownBy(() -> service.create(create("1", TransactionType.DEBIT, NOW, other.getId()), user))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    void create_categoriaInexistente_lancaNotFound() {
        UUID id = UUID.randomUUID();
        when(categoryRepository.findById(id)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.create(create("1", TransactionType.DEBIT, NOW, id), user))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    void create_categoriaInativa_lancaBadRequest() {
        Category inactive = category(user.getId(), CategoryKind.EXPENSE, false);
        assertThatThrownBy(() -> service.create(create("1", TransactionType.DEBIT, NOW, inactive.getId()), user))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void create_categoriaIncompativelComTipo_lancaBadRequest() {
        assertThatThrownBy(() -> service.create(create("1", TransactionType.CREDIT, NOW, food.getId()), user))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void create_categoriaBoth_aceitaAmbosOsTipos() {
        Category both = category(null, CategoryKind.BOTH, true);
        service.create(create("1", TransactionType.CREDIT, NOW, both.getId()), user);
        service.create(create("1", TransactionType.DEBIT, NOW, both.getId()), user);
    }

    @Test
    void update_manual_trocaValorETipoMantendoSinal() {
        Category both = category(null, CategoryKind.BOTH, true);
        Transactions t = existing(TransactionSource.MANUAL, "-10.00", both.getId());

        TransactionDetailDTO out = service.update(t.getId(),
                new UpdateTransactionDTO("  Novo ", new BigDecimal("20"), TransactionType.CREDIT, null, null), user);

        assertThat(out.amount()).isEqualByComparingTo("20.00");
        assertThat(out.description()).isEqualTo("Novo");
        assertThat(out.type()).isEqualTo("CREDIT");
    }

    @Test
    void update_manualSoValor_preservaSinalDoDebito() {
        Transactions t = existing(TransactionSource.MANUAL, "-10.00", food.getId());

        assertThat(service.update(t.getId(), new UpdateTransactionDTO(null, new BigDecimal("7.25"), null, null, null), user)
                .amount()).isEqualByComparingTo("-7.25");
    }

    @Test
    void update_manualTipoIncompativelComCategoriaAtual_lancaBadRequest() {
        Transactions t = existing(TransactionSource.MANUAL, "-10.00", food.getId());

        assertThatThrownBy(() -> service.update(t.getId(), new UpdateTransactionDTO(null, null, TransactionType.CREDIT, null, null), user))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void update_manualDataAlemDoLimite_lancaBadRequest() {
        Transactions t = existing(TransactionSource.MANUAL, "-10.00", food.getId());

        assertThatThrownBy(() -> service.update(t.getId(), new UpdateTransactionDTO(null, null, null, NOW.plusYears(2), null), user))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void update_manualCategoriaDeOutroUsuario_lancaNotFound() {
        Transactions t = existing(TransactionSource.MANUAL, "-10.00", food.getId());
        Category other = category(UUID.randomUUID(), CategoryKind.EXPENSE, true);

        assertThatThrownBy(() -> service.update(t.getId(), new UpdateTransactionDTO(null, null, null, null, other.getId()), user))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    void update_pluggySoCategoria_marcaOverridden() {
        Transactions t = existing(TransactionSource.PLUGGY, "-10.00", Category.OTHERS_ID);

        TransactionDetailDTO out = service.update(t.getId(), new UpdateTransactionDTO(null, null, null, null, food.getId()), user);

        assertThat(out.categoryOverridden()).isTrue();
        assertThat(out.categoryId()).isEqualTo(food.getId());
    }

    @Test
    void update_pluggyOutroCampoOuSemCategoria_lancaBadRequest() {
        Transactions t = existing(TransactionSource.PLUGGY, "-10.00", Category.OTHERS_ID);

        assertThatThrownBy(() -> service.update(t.getId(), new UpdateTransactionDTO("x", null, null, null, food.getId()), user))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.update(t.getId(), new UpdateTransactionDTO(null, null, null, null, null), user))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void update_deOutroUsuario_lancaNotFound() {
        UUID id = UUID.randomUUID();
        when(transactionsRepository.findByUserIdAndTransactionIdForUpdate(user.getId(), id)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.update(id, new UpdateTransactionDTO("x", null, null, null, null), user))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    void delete_manual_apaga() {
        Transactions t = existing(TransactionSource.MANUAL, "-10.00", food.getId());

        service.delete(t.getId(), user);

        verify(transactionsRepository).delete(t);
    }

    @Test
    void delete_pluggy_lancaBadRequest() {
        Transactions t = existing(TransactionSource.PLUGGY, "-10.00", food.getId());

        assertThatThrownBy(() -> service.delete(t.getId(), user)).isInstanceOf(BadRequestException.class);
        verify(transactionsRepository, never()).delete(any(Transactions.class));
    }

    @Test
    void delete_deOutroUsuario_lancaNotFound() {
        UUID id = UUID.randomUUID();
        when(transactionsRepository.findByUserIdAndTransactionId(user.getId(), id)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.delete(id, user)).isInstanceOf(NotFoundException.class);
    }

    @Test
    void findById_proprio_retornaComNomeDaCategoria() {
        Transactions t = existing(TransactionSource.MANUAL, "-10.00", food.getId());

        assertThat(service.findById(t.getId(), user).categoryName()).isEqualTo("Cat");
    }

    // ----- list -----

    private TransactionListFilterDTO filter(java.time.LocalDate start, java.time.LocalDate end, List<UUID> cats,
                                            BigDecimal min, BigDecimal max) {
        return new TransactionListFilterDTO(start, end, cats, null, null, null, min, max, null);
    }

    @Test
    void list_startAfterEnd_throwsBadRequest() {
        var f = filter(java.time.LocalDate.of(2026, 5, 2), java.time.LocalDate.of(2026, 5, 1), null, null, null);

        assertThatThrownBy(() -> service.list(f, org.springframework.data.domain.PageRequest.of(0, 10), user))
                .isInstanceOf(BadRequestException.class);
        verify(transactionsRepository, never()).findAll(any(org.springframework.data.jpa.domain.Specification.class), any(org.springframework.data.domain.Pageable.class));
    }

    @Test
    void list_minGreaterThanMax_throwsBadRequest() {
        var f = filter(null, null, null, new BigDecimal("50"), new BigDecimal("10"));

        assertThatThrownBy(() -> service.list(f, org.springframework.data.domain.PageRequest.of(0, 10), user))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void list_negativeAmount_throwsBadRequest() {
        var f = filter(null, null, null, new BigDecimal("-1"), null);

        assertThatThrownBy(() -> service.list(f, org.springframework.data.domain.PageRequest.of(0, 10), user))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void list_categoryOfOtherUser_throwsNotFound() {
        Category foreign = category(UUID.randomUUID(), CategoryKind.EXPENSE, true);
        when(categoryRepository.findAllById(any(Iterable.class))).thenReturn(List.of(foreign));
        var f = filter(null, null, List.of(foreign.getId()), null, null);

        assertThatThrownBy(() -> service.list(f, org.springframework.data.domain.PageRequest.of(0, 10), user))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    void list_unknownCategory_throwsNotFound() {
        when(categoryRepository.findAllById(any(Iterable.class))).thenReturn(List.of());
        var f = filter(null, null, List.of(UUID.randomUUID()), null, null);

        assertThatThrownBy(() -> service.list(f, org.springframework.data.domain.PageRequest.of(0, 10), user))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    void list_validFilter_returnsPageWithCategoryNames() {
        Transactions t = existing(TransactionSource.MANUAL, "-10.00", food.getId());
        when(categoryRepository.findAllById(any(Iterable.class))).thenReturn(List.of(food));
        when(transactionsRepository.findAll(any(org.springframework.data.jpa.domain.Specification.class), any(org.springframework.data.domain.Pageable.class)))
                .thenReturn(new org.springframework.data.domain.PageImpl<>(List.of(t)));
        var f = filter(java.time.LocalDate.of(2026, 1, 1), java.time.LocalDate.of(2026, 1, 31), List.of(food.getId()),
                new BigDecimal("1"), new BigDecimal("20"));

        var page = service.list(f, org.springframework.data.domain.PageRequest.of(0, 10), user);

        assertThat(page.getContent()).hasSize(1);
        assertThat(page.getContent().get(0).categoryName()).isEqualTo("Cat");
    }

    @Test
    void list_countsAs_comesFromTheTotalsRules() {
        Transactions expense = existing(TransactionSource.PLUGGY, "-10.00", food.getId());
        Transactions income = existing(TransactionSource.PLUGGY, "10.00", food.getId());
        Transactions ownTransfer = existing(TransactionSource.PLUGGY, "-10.00", food.getId());
        when(transactionsRepository.findAll(any(org.springframework.data.jpa.domain.Specification.class), any(org.springframework.data.domain.Pageable.class)))
                .thenReturn(new org.springframework.data.domain.PageImpl<>(List.of(expense, income, ownTransfer)));
        when(transactionsRepository.findIdsCountedAsExpense(any())).thenReturn(java.util.Set.of(expense.getId()));
        when(transactionsRepository.findIdsCountedAsIncome(any())).thenReturn(java.util.Set.of(income.getId()));

        var page = service.list(filter(null, null, null, null, null), org.springframework.data.domain.PageRequest.of(0, 10), user);

        assertThat(page.getContent()).extracting(TransactionDetailDTO::countsAs)
                .containsExactly(TransactionCountsAs.EXPENSE, TransactionCountsAs.INCOME, TransactionCountsAs.NONE);
    }

    @Test
    void list_emptyResult_returnsEmptyPage() {
        when(transactionsRepository.findAll(any(org.springframework.data.jpa.domain.Specification.class), any(org.springframework.data.domain.Pageable.class)))
                .thenReturn(org.springframework.data.domain.Page.empty());

        var page = service.list(filter(null, null, null, null, null), org.springframework.data.domain.PageRequest.of(0, 10), user);

        assertThat(page.getContent()).isEmpty();
    }

    @Test
    void list_sortByUnknownProperty_throwsBadRequest() {
        var pg = org.springframework.data.domain.PageRequest.of(0, 10, org.springframework.data.domain.Sort.by("foo"));

        assertThatThrownBy(() -> service.list(filter(null, null, null, null, null), pg, user))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void list_sortByDate_appendsIdDescTieBreaker() {
        when(transactionsRepository.findAll(any(org.springframework.data.jpa.domain.Specification.class), any(org.springframework.data.domain.Pageable.class)))
                .thenReturn(org.springframework.data.domain.Page.empty());
        var pg = org.springframework.data.domain.PageRequest.of(0, 10, org.springframework.data.domain.Sort.by("amount"));
        ArgumentCaptor<org.springframework.data.domain.Pageable> cap = ArgumentCaptor.forClass(org.springframework.data.domain.Pageable.class);

        service.list(filter(null, null, null, null, null), pg, user);

        verify(transactionsRepository).findAll(any(org.springframework.data.jpa.domain.Specification.class), cap.capture());
        assertThat(cap.getValue().getSort().getOrderFor("amount")).isNotNull();
        assertThat(cap.getValue().getSort().getOrderFor("id").getDirection()).isEqualTo(org.springframework.data.domain.Sort.Direction.DESC);
    }

    @Test
    void create_manual_aprendeRegraDaDescricaoComACategoria() {
        service.create(create("10", TransactionType.DEBIT, NOW, food.getId()), user);

        verify(ruleService).learn(user.getId(), "Mercado", TransactionType.DEBIT, food.getId());
    }

    @Test
    void create_categoriaInvalida_naoAprende() {
        Category other = category(UUID.randomUUID(), CategoryKind.EXPENSE, true);

        assertThatThrownBy(() -> service.create(create("10", TransactionType.DEBIT, NOW, other.getId()), user))
                .isInstanceOf(NotFoundException.class);
        verify(ruleService, never()).learn(any(), any(), any(), any());
    }

    @Test
    void update_manualTrocaCategoria_aprendeComDescricaoAtual() {
        Category other = category(user.getId(), CategoryKind.EXPENSE, true);
        Transactions t = existing(TransactionSource.MANUAL, "-10.00", food.getId());

        service.update(t.getId(), new UpdateTransactionDTO("Padaria", null, null, null, other.getId()), user);

        verify(ruleService).learn(user.getId(), "Padaria", TransactionType.DEBIT, other.getId());
    }

    @Test
    void update_manualSemTrocarCategoria_naoAprende() {
        Transactions t = existing(TransactionSource.MANUAL, "-10.00", food.getId());

        service.update(t.getId(), new UpdateTransactionDTO(null, new BigDecimal("7"), null, null, food.getId()), user);

        verify(ruleService, never()).learn(any(), any(), any(), any());
    }

    @Test
    void update_pluggyTrocaCategoria_aprendeSugestao() {
        Transactions t = existing(TransactionSource.PLUGGY, "-10.00", Category.OTHERS_ID);

        service.update(t.getId(), new UpdateTransactionDTO(null, null, null, null, food.getId()), user);

        verify(ruleService).learn(user.getId(), "Orig", TransactionType.DEBIT, food.getId());
    }

    @Test
    void update_pluggyEstornoOuPagamentoDeFatura_naoAprende() {
        for (com.example.financas.pluggy.domain.entity.CardMovement movement
                : com.example.financas.pluggy.domain.entity.CardMovement.values()) {
            Transactions t = existing(TransactionSource.PLUGGY, "-10.00", Category.OTHERS_ID);
            t.setCardMovement(movement);

            assertThat(service.update(t.getId(), new UpdateTransactionDTO(null, null, null, null, food.getId()), user)
                    .categoryId()).isEqualTo(food.getId());
        }

        verify(ruleService, never()).learn(any(), any(), any(), any());
    }

    @Test
    void update_pluggyCategorizadaPorRegra_correcaoZeraCategoryByRule() {
        Transactions t = existing(TransactionSource.PLUGGY, "-10.00", UUID.randomUUID());
        t.setCategoryByRule(true);

        TransactionDetailDTO out = service.update(t.getId(),
                new UpdateTransactionDTO(null, null, null, null, food.getId()), user);

        assertThat(out.categoryByRule()).isFalse();
        assertThat(out.categoryOverridden()).isTrue();
    }
}
