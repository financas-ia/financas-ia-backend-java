package com.example.financas.pluggy.service;

import com.example.financas.category.domain.entity.Category;
import com.example.financas.category.domain.entity.CategoryKind;
import com.example.financas.category.domain.entity.CategoryRule;
import com.example.financas.category.service.CategorizationService;
import com.example.financas.category.service.CategoryCandidates;
import com.example.financas.category.service.CategoryRuleService;
import com.example.financas.category.service.CategorySuggestion;
import com.example.financas.category.service.CautionReason;
import com.example.financas.category.service.DescriptionClassifier;
import com.example.financas.pluggy.domain.dto.CategorizationCandidateDTO;
import com.example.financas.pluggy.domain.dto.UncategorizedGroupDTO;
import com.example.financas.pluggy.domain.dto.UncategorizedGroupsDTO;
import com.example.financas.pluggy.domain.entity.TransactionType;
import com.example.financas.pluggy.repository.TransactionsRepository;
import com.example.financas.shared.exception.NotFoundException;
import com.example.financas.user.domain.entity.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.transaction.PlatformTransactionManager;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class UncategorizedReviewServiceTest {

    private static final OffsetDateTime NOW = OffsetDateTime.parse("2026-12-20T12:00:00Z");

    private TransactionsRepository repository;
    private CategoryRuleService ruleService;
    private CategoryCandidates categoryCandidates;
    private CategorizationService categorizationService;
    private PlatformTransactionManager transactionManager;
    private UncategorizedReviewService service;
    private User user;
    private Category leisure;

    @BeforeEach
    void setup() {
        repository = mock(TransactionsRepository.class);
        ruleService = mock(CategoryRuleService.class);
        categoryCandidates = mock(CategoryCandidates.class);
        categorizationService = mock(CategorizationService.class);
        transactionManager = mock(PlatformTransactionManager.class);
        service = new UncategorizedReviewService(repository, ruleService, categoryCandidates, categorizationService,
                new DescriptionClassifier(List.of("mercado livre")), transactionManager);
        user = new User();
        user.setId(UUID.randomUUID());
        leisure = new Category();
        leisure.setId(UUID.randomUUID());
        leisure.setName("Lazer");
        leisure.setKind(CategoryKind.EXPENSE);
        leisure.setActive(true);
        when(categoryCandidates.list(user.getId(), null)).thenReturn(List.of(leisure));
    }

    private static CategorizationCandidateDTO candidate(String description, String amount, int daysAgo) {
        return new CategorizationCandidateDTO(UUID.randomUUID(), NOW.minusDays(daysAgo), new BigDecimal(amount),
                new BigDecimal(amount).signum() < 0 ? "DEBIT" : "CREDIT", description, "Conta");
    }

    private void candidates(CategorizationCandidateDTO... list) {
        when(repository.findCategorizationCandidates(eq(user.getId()), eq(Category.OTHERS_ID), any(Pageable.class)))
                .thenReturn(Arrays.asList(list));
    }

    private void rule(String key, Category category, boolean conflict) {
        CategoryRule rule = new CategoryRule();
        rule.setDescriptionKey(key);
        rule.setCategoryId(category.getId());
        rule.setConflictAt(conflict ? NOW.toInstant() : null);
        when(ruleService.currentByKeys(eq(user.getId()), anyCollection())).thenReturn(Map.of(key, rule));
    }

    @Test
    void groups_ordenaPorQuantidadeComSomaEPeriodoSemUsarIa() {
        var newest = candidate("ELETROBRAS", "-100.10", 1);
        var smart = candidate("SMART FIT 123456", "-99.90", 2);
        candidates(newest, smart, candidate("Smart Fit", "-99.90", 3), candidate("eletrobras", "-100.20", 4),
                candidate("smart fit", "-99.90", 5));

        UncategorizedGroupsDTO out = service.groups(PageRequest.of(0, 20), user);

        assertThat(out.content()).extracting(UncategorizedGroupDTO::count).containsExactly(3, 2);
        UncategorizedGroupDTO first = out.content().get(0);
        assertThat(first.sampleTransactionId()).isEqualTo(smart.id());
        assertThat(first.totalAmount()).isEqualByComparingTo("-299.70");
        assertThat(first.firstDate()).isEqualTo(NOW.minusDays(5));
        assertThat(first.lastDate()).isEqualTo(NOW.minusDays(2));
        assertThat(out.content().get(1).sampleTransactionId()).isEqualTo(newest.id());
        assertThat(out.totalElements()).isEqualTo(2);
        assertThat(out.truncated()).isFalse();
        verifyNoInteractions(categorizationService);
    }

    @Test
    void groups_separaTiposENaoJuntaDescricoesSoComNumeros() {
        var a = candidate("123456", "-1.00", 1);
        var b = candidate("99887766", "-1.00", 2);
        candidates(a, b, candidate("loja", "-1.00", 3), candidate("loja", "1.00", 4));

        UncategorizedGroupsDTO out = service.groups(PageRequest.of(0, 20), user);

        assertThat(out.content()).hasSize(4).allMatch(g -> g.count() == 1);
        assertThat(out.content().get(0).sampleTransactionId()).isEqualTo(a.id());
        assertThat(out.content().get(0).caution()).isEqualTo(CautionReason.VAGUE);
        assertThat(out.content()).extracting(UncategorizedGroupDTO::type)
                .contains(TransactionType.DEBIT, TransactionType.CREDIT);
    }

    @Test
    void groups_regraViraSugestaoEConflitoSemConsultaPorGrupo() {
        candidates(candidate("netflix", "-1.00", 1), candidate("netflix", "1.00", 2),
                candidate("pix enviado", "-1.00", 3));
        rule("netflix", leisure, true);

        List<UncategorizedGroupDTO> out = service.groups(PageRequest.of(0, 20), user).content();

        assertThat(out.get(0).suggestion().source()).isEqualTo(CategorySuggestion.Source.RULE);
        assertThat(out.get(0).suggestion().categoryId()).isEqualTo(leisure.getId());
        assertThat(out.get(0).caution()).isEqualTo(CautionReason.CONFLICT);
        // Categoria de despesa nao e sugerida para o grupo de CREDIT.
        assertThat(out.get(1).suggestion()).isNull();
        assertThat(out.get(2).suggestion()).isNull();
        assertThat(out.get(2).caution()).isEqualTo(CautionReason.VAGUE);
        verify(ruleService, times(1)).currentByKeys(user.getId(), Set.of("netflix"));
        verify(categoryCandidates, times(1)).list(user.getId(), null);
    }

    @Test
    void groups_limitaPaginaA30EMarcaTruncado() {
        List<CategorizationCandidateDTO> list = new ArrayList<>(IntStream.range(0, 5001)
                .mapToObj(i -> candidate("loja " + (char) ('a' + i % 26) + (char) ('a' + i / 26 % 26), "-1.00", 1))
                .toList());
        candidates(list.toArray(CategorizationCandidateDTO[]::new));

        UncategorizedGroupsDTO out = service.groups(PageRequest.of(1, 100), user);

        assertThat(out.size()).isEqualTo(30);
        assertThat(out.number()).isEqualTo(1);
        assertThat(out.content()).hasSize(30);
        assertThat(out.truncated()).isTrue();
        assertThat(out.totalPages()).isEqualTo((int) Math.ceil(out.totalElements() / 30.0));
    }

    @Test
    void groups_semCandidatas_paginaVazia() {
        candidates();

        UncategorizedGroupsDTO out = service.groups(PageRequest.of(0, 20), user);

        assertThat(out.content()).isEmpty();
        assertThat(out.totalElements()).isZero();
        assertThat(out.totalPages()).isZero();
    }

    private void samples(Set<UUID> stillCandidates, CategorizationCandidateDTO... owned) {
        when(repository.findCategorizationSummaries(eq(user.getId()), anyCollection()))
                .thenReturn(Arrays.asList(owned));
        when(repository.findCategorizationCandidateIds(eq(user.getId()), anyCollection(), eq(Category.OTHERS_ID)))
                .thenReturn(stillCandidates);
    }

    @Test
    void suggest_enviaSoCandidatasNaoVagasDepoisDeFecharATransacao() {
        var netflix = candidate("netflix", "-1.00", 1);
        var vague = candidate("PIX enviado", "-1.00", 1);
        var gone = candidate("spotify", "-1.00", 1);
        samples(Set.of(netflix.id(), vague.id()), netflix, vague, gone);
        var query = new CategorizationService.Query("netflix", TransactionType.DEBIT);
        when(categorizationService.suggestBatch(user.getId(), List.of(query))).thenReturn(
                new CategorizationService.BatchResult(List.of(Optional.of(new CategorySuggestion(leisure.getId(),
                        "Lazer", CategorySuggestion.Source.AI))), false));

        var out = service.suggest(List.of(gone.id(), netflix.id(), vague.id(), netflix.id()), user);

        assertThat(out.aiAvailable()).isFalse();
        assertThat(out.suggestions()).extracting(s -> s.sampleTransactionId())
                .containsExactly(gone.id(), netflix.id(), vague.id());
        assertThat(out.suggestions().get(0).suggestion()).isNull();
        assertThat(out.suggestions().get(1).suggestion().categoryId()).isEqualTo(leisure.getId());
        assertThat(out.suggestions().get(2).suggestion()).isNull();
        InOrder order = inOrder(transactionManager, categorizationService);
        order.verify(transactionManager).commit(any());
        order.verify(categorizationService).suggestBatch(any(), any());
    }

    @Test
    void suggest_idDeOutroUsuario_lancaNotFoundSemChamarIa() {
        var mine = candidate("netflix", "-1.00", 1);
        samples(Set.of(mine.id()), mine);

        assertThatThrownBy(() -> service.suggest(List.of(mine.id(), UUID.randomUUID()), user))
                .isInstanceOf(NotFoundException.class);
        verifyNoInteractions(categorizationService);
    }
}
