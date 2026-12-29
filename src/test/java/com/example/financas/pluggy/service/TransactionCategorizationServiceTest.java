package com.example.financas.pluggy.service;

import com.example.financas.category.domain.entity.Category;
import com.example.financas.category.domain.entity.CategoryKind;
import com.example.financas.category.domain.entity.CategoryRule;
import com.example.financas.category.repository.CategoryRepository;
import com.example.financas.category.service.CategoryRuleService;
import com.example.financas.category.service.CautionReason;
import com.example.financas.category.service.DescriptionClassifier;
import com.example.financas.pluggy.domain.dto.CategorizationCandidateDTO;
import com.example.financas.pluggy.domain.dto.CategorizeRequestDTO;
import com.example.financas.pluggy.domain.dto.CategorizeResponseDTO;
import com.example.financas.pluggy.domain.dto.SimilarTransactionDTO;
import com.example.financas.pluggy.domain.dto.SimilarTransactionsResponseDTO;
import com.example.financas.pluggy.domain.entity.TransactionType;
import com.example.financas.pluggy.domain.entity.Transactions;
import com.example.financas.pluggy.repository.TransactionsRepository;
import com.example.financas.shared.exception.NotFoundException;
import com.example.financas.shared.exception.dto.BadRequestException;
import com.example.financas.user.domain.entity.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class TransactionCategorizationServiceTest {

    private static final OffsetDateTime NOW = OffsetDateTime.parse("2026-12-20T12:00:00Z");

    private TransactionsRepository transactionsRepository;
    private CategoryRepository categoryRepository;
    private CategoryRuleService ruleService;
    private TransactionCategorizationService service;
    private User user;
    private Category leisure;

    @BeforeEach
    void setup() {
        transactionsRepository = mock(TransactionsRepository.class);
        categoryRepository = mock(CategoryRepository.class);
        ruleService = mock(CategoryRuleService.class);
        service = new TransactionCategorizationService(transactionsRepository, categoryRepository, ruleService,
                new DescriptionClassifier(List.of("mercado livre")));
        user = new User();
        user.setId(UUID.randomUUID());
        leisure = category(null, CategoryKind.EXPENSE, true);
    }

    private Category category(UUID owner, CategoryKind kind, boolean active) {
        Category c = new Category();
        c.setId(UUID.randomUUID());
        c.setOwnerId(owner);
        c.setKind(kind);
        c.setActive(active);
        when(categoryRepository.findById(c.getId())).thenReturn(Optional.of(c));
        return c;
    }

    private Transactions tx(String description, String amount) {
        Transactions t = new Transactions();
        t.setId(UUID.randomUUID());
        t.setDescription(description);
        t.setAmount(new BigDecimal(amount));
        t.setType(new BigDecimal(amount).signum() < 0 ? "DEBIT" : "CREDIT");
        t.setUser(user);
        return t;
    }

    private static CategorizationCandidateDTO candidate(String description, String amount) {
        return new CategorizationCandidateDTO(UUID.randomUUID(), NOW, new BigDecimal(amount),
                new BigDecimal(amount).signum() < 0 ? "DEBIT" : "CREDIT", description, "Conta");
    }

    private Transactions reference(String description, String amount, CategorizationCandidateDTO... candidates) {
        Transactions t = tx(description, amount);
        when(transactionsRepository.findByUserIdAndTransactionId(user.getId(), t.getId())).thenReturn(Optional.of(t));
        when(transactionsRepository.findCategorizationCandidates(eq(user.getId()), eq(Category.OTHERS_ID),
                any(Pageable.class))).thenReturn(Arrays.asList(candidates));
        return t;
    }

    /** As linhas sao do usuario; {@code candidates} sao as que continuam candidatas. */
    private void locked(List<Transactions> owned, Transactions... candidates) {
        when(transactionsRepository.lockByUserIdAndIds(eq(user.getId()), anyCollection())).thenReturn(owned);
        Set<UUID> ids = Arrays.stream(candidates).map(Transactions::getId)
                .collect(java.util.stream.Collectors.toSet());
        when(transactionsRepository.findCategorizationCandidateIds(eq(user.getId()), anyCollection(),
                eq(Category.OTHERS_ID))).thenReturn(ids);
    }

    private static CategorizeRequestDTO.Assignment assign(Category c, Transactions... transactions) {
        return new CategorizeRequestDTO.Assignment(c.getId(),
                Arrays.stream(transactions).map(Transactions::getId).toList());
    }

    private static CategorizeRequestDTO request(CategorizeRequestDTO.Assignment... assignments) {
        return new CategorizeRequestDTO(List.of(assignments));
    }

    private void verifyNothingApplied() {
        verify(transactionsRepository, never()).applyCategoryToCandidates(any(), anyCollection(), any(), any());
        verifyNoInteractions(ruleService);
    }

    @Test
    void findSimilar_mesmaDescricaoNormalizadaEMesmoTipo_listaNaOrdemRecebida() {
        var first = candidate("uber trip 9876", "-10.00");
        var second = candidate("UBER *TRIP 1234", "-20.00");
        Transactions t = reference("UBER *TRIP 1234", "-10.00", first, candidate("uber trip 1111", "10.00"),
                candidate("NETFLIX.COM", "-30.00"), second);

        SimilarTransactionsResponseDTO out = service.findSimilar(t.getId(), user);

        assertThat(out.items()).extracting(SimilarTransactionDTO::id).containsExactly(first.id(), second.id());
        assertThat(out.total()).isEqualTo(2);
        assertThat(out.truncated()).isFalse();
        assertThat(out.preselected()).isTrue();
        assertThat(out.caution()).isNull();
        assertThat(out.items().get(0).date()).isEqualTo(NOW);
        assertThat(out.items().get(0).amount()).isEqualByComparingTo("-10.00");
    }

    @Test
    void findSimilar_descricaoSoComNumeros_trazNoMaximoAPropriaTransacao() {
        Transactions t = tx("123456", "-10.00");
        var own = new CategorizationCandidateDTO(t.getId(), NOW, t.getAmount(), "DEBIT", "123456", "Conta");
        when(transactionsRepository.findByUserIdAndTransactionId(user.getId(), t.getId())).thenReturn(Optional.of(t));
        when(transactionsRepository.findCategorizationCandidates(eq(user.getId()), eq(Category.OTHERS_ID),
                any(Pageable.class))).thenReturn(List.of(candidate("99887766", "-5.00"), own));

        SimilarTransactionsResponseDTO out = service.findSimilar(t.getId(), user);

        assertThat(out.items()).extracting(SimilarTransactionDTO::id).containsExactly(t.getId());
        assertThat(out.total()).isEqualTo(1);
        assertThat(out.preselected()).isFalse();
        assertThat(out.caution()).isEqualTo(CautionReason.VAGUE);
    }

    @Test
    void findSimilar_descricaoSoComNumerosQueNaoECandidata_naoTrazNada() {
        Transactions t = reference("123456", "-10.00", candidate("99887766", "-5.00"));

        assertThat(service.findSimilar(t.getId(), user).items()).isEmpty();
    }

    @Test
    void categorize_ensinaEmOrdemDaChaveMantendoAUltimaEscolhaDaMesmaChave() {
        Category income = category(user.getId(), CategoryKind.INCOME, true);
        Transactions zoo = tx("zoo", "-1.00");
        Transactions storeDebit = tx("loja", "-1.00");
        Transactions storeCredit = tx("loja", "1.00");
        Transactions bakery = tx("acai", "-1.00");
        locked(List.of(zoo, storeDebit, storeCredit, bakery), zoo, storeDebit, storeCredit, bakery);

        service.categorize(request(assign(leisure, zoo, storeDebit), assign(income, storeCredit),
                assign(leisure, bakery)), user);

        var order = org.mockito.Mockito.inOrder(ruleService);
        order.verify(ruleService).learn(user.getId(), "acai", TransactionType.DEBIT, leisure.getId());
        order.verify(ruleService).learn(user.getId(), "loja", TransactionType.DEBIT, leisure.getId());
        order.verify(ruleService).learn(user.getId(), "loja", TransactionType.CREDIT, income.getId());
        order.verify(ruleService).learn(user.getId(), "zoo", TransactionType.DEBIT, leisure.getId());
        verifyNoMoreInteractions(ruleService);
    }

    @Test
    void findSimilar_descricaoComCuidado_naoPreSeleciona() {
        Transactions t = reference("Mercado Livre", "-10.00", candidate("Mercado Livre", "-5.00"));

        SimilarTransactionsResponseDTO out = service.findSimilar(t.getId(), user);

        assertThat(out.preselected()).isFalse();
        assertThat(out.caution()).isEqualTo(CautionReason.MARKETPLACE);
        assertThat(out.items()).hasSize(1);
    }

    @Test
    void findSimilar_maisDe500Iguais_trazTotalRealE500Itens() {
        var candidates = IntStream.range(0, 501).mapToObj(i -> candidate("netflix", "-1.00"))
                .toArray(CategorizationCandidateDTO[]::new);
        Transactions t = reference("netflix", "-1.00", candidates);

        SimilarTransactionsResponseDTO out = service.findSimilar(t.getId(), user);

        assertThat(out.total()).isEqualTo(501);
        assertThat(out.items()).hasSize(500);
        assertThat(out.truncated()).isTrue();
    }

    @Test
    void findSimilar_maisDe5000Candidatas_analisaAs5000MaisRecentesEMarcaTruncado() {
        List<CategorizationCandidateDTO> candidates = new ArrayList<>();
        for (int i = 0; i < 5000; i++) {
            candidates.add(candidate("outra", "-1.00"));
        }
        candidates.add(candidate("netflix", "-1.00"));
        Transactions t = reference("netflix", "-1.00", candidates.toArray(CategorizationCandidateDTO[]::new));

        SimilarTransactionsResponseDTO out = service.findSimilar(t.getId(), user);

        assertThat(out.total()).isZero();
        assertThat(out.truncated()).isTrue();
    }

    @Test
    void findSimilar_transacaoDeOutroUsuario_lancaNotFound() {
        UUID id = UUID.randomUUID();
        when(transactionsRepository.findByUserIdAndTransactionId(user.getId(), id)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.findSimilar(id, user)).isInstanceOf(NotFoundException.class);
        verify(transactionsRepository, never()).findCategorizationCandidates(any(), any(), any());
    }

    @Test
    void categorize_aplicaSoAsCandidatasEContaAsIgnoradas() {
        Transactions a = tx("NETFLIX.COM", "-10.00");
        Transactions b = tx("NETFLIX.COM", "-10.00");
        Transactions corrected = tx("NETFLIX.COM", "-10.00");
        locked(List.of(a, b, corrected), a, b);

        CategorizeResponseDTO out = service.categorize(request(assign(leisure, a, corrected, b)), user);

        assertThat(out.applied()).isEqualTo(2);
        assertThat(out.skipped()).isEqualTo(1);
        assertThat(out.appliedIds()).containsExactly(a.getId(), b.getId());
        verify(transactionsRepository).applyCategoryToCandidates(user.getId(), List.of(a.getId(), b.getId()),
                leisure.getId(), Category.OTHERS_ID);
        verify(ruleService).learn(user.getId(), "NETFLIX.COM", TransactionType.DEBIT, leisure.getId());
        verifyNoMoreInteractions(ruleService);
    }

    @Test
    void categorize_repetido_naoAplicaNemAprende() {
        Transactions a = tx("NETFLIX.COM", "-10.00");
        locked(List.of(a));

        CategorizeResponseDTO out = service.categorize(request(assign(leisure, a)), user);

        assertThat(out.applied()).isZero();
        assertThat(out.skipped()).isEqualTo(1);
        assertThat(out.appliedIds()).isEmpty();
        verifyNothingApplied();
    }

    @Test
    void categorize_mesmaDescricaoETipoComCategoriasDiferentes_naoAprendeEssaDescricao() {
        Category health = category(user.getId(), CategoryKind.EXPENSE, true);
        Transactions a = tx("LOJA 12", "-10.00");
        Transactions b = tx("LOJA 34", "-10.00");
        Transactions c = tx("ACADEMIA", "-10.00");
        locked(List.of(a, b, c), a, b, c);

        service.categorize(request(assign(leisure, a), assign(health, b, c)), user);

        verify(transactionsRepository, times(2)).applyCategoryToCandidates(eq(user.getId()), anyCollection(), any(),
                eq(Category.OTHERS_ID));
        verify(ruleService).learn(user.getId(), "ACADEMIA", TransactionType.DEBIT, health.getId());
        // Categorias diferentes para a mesma descricao nao ensinam, mas pausam a regra automatica.
        verify(ruleService).pause(user.getId(), "LOJA 12", TransactionType.DEBIT);
        verifyNoMoreInteractions(ruleService);
    }

    @Test
    void categorize_idDeOutroUsuarioNoMeio_lancaNotFoundSemAplicar() {
        Transactions mine = tx("a", "-1.00");
        Transactions foreign = tx("a", "-1.00");
        locked(List.of(mine), mine);

        assertThatThrownBy(() -> service.categorize(request(assign(leisure, mine, foreign)), user))
                .isInstanceOf(NotFoundException.class);
        verifyNothingApplied();
    }

    @Test
    void categorize_categoriaDeOutroUsuarioNaSegundaAtribuicao_lancaNotFoundSemAplicar() {
        Category foreign = category(UUID.randomUUID(), CategoryKind.EXPENSE, true);
        Transactions a = tx("a", "-1.00");
        Transactions b = tx("b", "-1.00");
        locked(List.of(a, b), a, b);

        assertThatThrownBy(() -> service.categorize(request(assign(leisure, a), assign(foreign, b)), user))
                .isInstanceOf(NotFoundException.class);
        verifyNothingApplied();
    }

    @Test
    void categorize_categoriaInativaOuIncompativel_lancaBadRequestSemAplicar() {
        Category inactive = category(user.getId(), CategoryKind.EXPENSE, false);
        Transactions debit = tx("a", "-1.00");
        Transactions credit = tx("a", "1.00");
        locked(List.of(debit, credit), debit, credit);

        assertThatThrownBy(() -> service.categorize(request(assign(inactive, debit, credit)), user))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.categorize(request(assign(leisure, debit, credit)), user))
                .isInstanceOf(BadRequestException.class);
        verifyNothingApplied();
    }

    @Test
    void categorize_idRepetidoOuMaisDe500_lancaBadRequestSemConsultar() {
        Transactions a = tx("a", "-1.00");
        var many = new CategorizeRequestDTO.Assignment(leisure.getId(),
                IntStream.range(0, 300).mapToObj(i -> UUID.randomUUID()).toList());
        var more = new CategorizeRequestDTO.Assignment(leisure.getId(),
                IntStream.range(0, 201).mapToObj(i -> UUID.randomUUID()).toList());

        assertThatThrownBy(() -> service.categorize(request(assign(leisure, a), assign(leisure, a)), user))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.categorize(request(many, more), user))
                .isInstanceOf(BadRequestException.class);
        verifyNoInteractions(transactionsRepository);
    }

    private CategoryRule storedRule(TransactionType autoType, java.time.Instant conflictAt) {
        CategoryRule rule = new CategoryRule();
        rule.setId(UUID.randomUUID());
        rule.setCategoryId(leisure.getId());
        rule.setAutoType(autoType);
        rule.setConflictAt(conflictAt);
        when(ruleService.current(user.getId(), "netflix")).thenReturn(Optional.of(rule));
        return rule;
    }

    @Test
    void findSimilar_semRegra_autoApplyElegivel() {
        Transactions t = reference("netflix", "-1.00");

        var autoApply = service.findSimilar(t.getId(), user).autoApply();

        assertThat(autoApply.eligible()).isTrue();
        assertThat(autoApply.reason()).isNull();
        assertThat(autoApply.rule()).isNull();
    }

    @Test
    void findSimilar_regraAutomatica_devolveRegraAtiva() {
        Transactions t = reference("netflix", "-1.00");
        CategoryRule rule = storedRule(TransactionType.DEBIT, null);

        var autoApply = service.findSimilar(t.getId(), user).autoApply();

        assertThat(autoApply.eligible()).isTrue();
        assertThat(autoApply.rule().id()).isEqualTo(rule.getId());
        assertThat(autoApply.rule().categoryId()).isEqualTo(leisure.getId());
        assertThat(autoApply.rule().active()).isTrue();
        assertThat(autoApply.rule().conflict()).isFalse();
        assertThat(autoApply.rule().categoryActive()).isTrue();
    }

    @Test
    void findSimilar_regraComCategoriaInativa_informaCategoryActiveFalse() {
        Transactions t = reference("netflix", "-1.00");
        storedRule(TransactionType.DEBIT, null);
        leisure.setActive(false);

        var rule = service.findSimilar(t.getId(), user).autoApply().rule();

        assertThat(rule.active()).isTrue();
        assertThat(rule.categoryActive()).isFalse();
    }

    @Test
    void findSimilar_transferenciaEntreContasProprias_naoElegivelComMotivoTransfer() {
        Transactions t = reference("netflix", "-1.00");
        t.setOwnTransfer(true);
        storedRule(null, NOW.toInstant());

        var autoApply = service.findSimilar(t.getId(), user).autoApply();

        assertThat(autoApply.eligible()).isFalse();
        assertThat(autoApply.reason()).isEqualTo(CautionReason.TRANSFER);
    }

    @Test
    void findSimilar_regraEmConflito_informaConflictSemPreSelecionar() {
        Transactions t = reference("netflix", "-1.00");
        storedRule(null, NOW.toInstant());

        SimilarTransactionsResponseDTO out = service.findSimilar(t.getId(), user);

        assertThat(out.caution()).isEqualTo(CautionReason.CONFLICT);
        assertThat(out.preselected()).isFalse();
        assertThat(out.autoApply().eligible()).isFalse();
        assertThat(out.autoApply().reason()).isEqualTo(CautionReason.CONFLICT);
        assertThat(out.autoApply().rule().active()).isFalse();
        assertThat(out.autoApply().rule().conflict()).isTrue();
    }

    @Test
    void findSimilar_estornoOuIntermediador_naoElegivel() {
        Transactions refund = reference("netflix", "1.00");
        refund.setCardMovement(com.example.financas.pluggy.domain.entity.CardMovement.REFUND);
        Transactions market = reference("Mercado Livre", "-1.00");

        var fromRefund = service.findSimilar(refund.getId(), user).autoApply();
        assertThat(fromRefund.eligible()).isFalse();
        assertThat(fromRefund.reason()).isNull();
        assertThat(service.findSimilar(market.getId(), user).autoApply().reason())
                .isEqualTo(CautionReason.MARKETPLACE);
    }

    private Transactions applied(Category category) {
        Transactions t = tx("netflix", "-1.00");
        t.setCategoryId(category.getId());
        t.setCategoryOverridden(true);
        return t;
    }

    @Test
    void categorize_manterEmOutros_aplicaEDevolveOId() {
        Category others = category(null, CategoryKind.BOTH, true);
        others.setId(Category.OTHERS_ID);
        when(categoryRepository.findById(Category.OTHERS_ID)).thenReturn(Optional.of(others));
        Transactions a = tx("netflix", "-1.00");
        locked(List.of(a), a);

        CategorizeResponseDTO out = service.categorize(request(assign(others, a)), user);

        assertThat(out.appliedIds()).containsExactly(a.getId());
        verify(transactionsRepository).applyCategoryToCandidates(user.getId(), List.of(a.getId()),
                Category.OTHERS_ID, Category.OTHERS_ID);
    }

    @Test
    void undo_devolveSoOQueContinuaNaCategoriaImportadoEEscolhido() {
        Transactions ok = applied(leisure);
        Transactions changed = applied(category(null, CategoryKind.EXPENSE, true));
        Transactions notChosen = applied(leisure);
        notChosen.setCategoryOverridden(false);
        Transactions manual = applied(leisure);
        manual.setSource(com.example.financas.pluggy.domain.entity.TransactionSource.MANUAL);
        leisure.setActive(false);
        locked(List.of(ok, changed, notChosen, manual));

        CategorizeResponseDTO out = service.undo(request(assign(leisure, ok, changed, notChosen, manual)), user);

        assertThat(out.appliedIds()).containsExactly(ok.getId());
        assertThat(out.skipped()).isEqualTo(3);
        verify(transactionsRepository).revertToOthers(user.getId(), List.of(ok.getId()), leisure.getId(),
                Category.OTHERS_ID);
        verifyNoInteractions(ruleService);
    }

    @Test
    void undo_idOuCategoriaDeOutroUsuario_lancaNotFoundSemAlterar() {
        Category foreign = category(UUID.randomUUID(), CategoryKind.EXPENSE, true);
        Transactions mine = applied(leisure);
        Transactions other = applied(leisure);
        locked(List.of(mine));

        assertThatThrownBy(() -> service.undo(request(assign(leisure, mine, other)), user))
                .isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> service.undo(request(assign(foreign, mine)), user))
                .isInstanceOf(NotFoundException.class);
        verify(transactionsRepository, never()).revertToOthers(any(), anyCollection(), any(), any());
    }

    @Test
    void categorize_manterEmOutros_naoEnsinaRegra() {
        Category others = category(null, CategoryKind.BOTH, true);
        others.setId(Category.OTHERS_ID);
        when(categoryRepository.findById(Category.OTHERS_ID)).thenReturn(Optional.of(others));
        var ruleRepository = mock(com.example.financas.category.repository.CategoryRuleRepository.class);
        var classifier = new DescriptionClassifier(List.of());
        var withRules = new TransactionCategorizationService(transactionsRepository, categoryRepository,
                new CategoryRuleService(ruleRepository, categoryRepository, classifier,
                        java.time.Clock.systemUTC()), classifier);
        Transactions a = tx("netflix", "-1.00");
        locked(List.of(a), a);
        when(ruleRepository.lockByUserIdAndDescriptionKey(user.getId(), "netflix")).thenReturn(Optional.empty());

        withRules.categorize(request(assign(others, a)), user);

        verify(ruleRepository).lockByUserIdAndDescriptionKey(user.getId(), "netflix");
        verifyNoMoreInteractions(ruleRepository);
    }
}
