package com.example.financas.category.service;

import com.example.financas.category.domain.entity.Category;
import com.example.financas.category.domain.entity.CategoryKind;
import com.example.financas.category.domain.entity.CategoryRule;
import com.example.financas.category.repository.CategoryRepository;
import com.example.financas.category.repository.CategoryRuleRepository;
import com.example.financas.pluggy.domain.entity.TransactionType;
import com.example.financas.shared.exception.NotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CategoryRuleServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-20T12:00:00Z");

    private CategoryRuleRepository ruleRepository;
    private CategoryRepository categoryRepository;
    private CategoryRuleService service;
    private final UUID userId = UUID.randomUUID();

    @BeforeEach
    void setup() {
        ruleRepository = mock(CategoryRuleRepository.class);
        categoryRepository = mock(CategoryRepository.class);
        service = new CategoryRuleService(ruleRepository, categoryRepository,
                new DescriptionClassifier(java.util.List.of("mercado livre")), Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private Category category(UUID owner, boolean active) {
        Category c = new Category();
        c.setId(UUID.randomUUID());
        c.setOwnerId(owner);
        c.setActive(active);
        when(categoryRepository.findById(c.getId())).thenReturn(Optional.of(c));
        return c;
    }

    private void rule(String key, Category c) {
        CategoryRule r = new CategoryRule();
        r.setUserId(userId);
        r.setDescriptionKey(key);
        r.setCategoryId(c.getId());
        when(ruleRepository.findByUserIdAndDescriptionKey(userId, key)).thenReturn(Optional.of(r));
    }

    private CategoryRule locked(Category c, TransactionType autoType) {
        CategoryRule r = new CategoryRule();
        r.setUserId(userId);
        r.setDescriptionKey("academia x");
        r.setCategoryId(c.getId());
        r.setAutoType(autoType);
        when(ruleRepository.lockByUserIdAndDescriptionKey(userId, "academia x")).thenReturn(Optional.of(r));
        return r;
    }

    private Category others() {
        Category others = category(null, true);
        others.setId(Category.OTHERS_ID);
        when(categoryRepository.findById(Category.OTHERS_ID)).thenReturn(Optional.of(others));
        return others;
    }

    @Test
    void learn_categoriaPadrao_fazUpsertComChaveNormalizada() {
        Category c = category(null, true);

        service.learn(userId, "UBER *TRIP 1234", TransactionType.DEBIT, c.getId());

        verify(ruleRepository).insertIfAbsent(any(UUID.class), org.mockito.ArgumentMatchers.eq(userId),
                org.mockito.ArgumentMatchers.eq("uber trip"), org.mockito.ArgumentMatchers.eq(c.getId()),
                org.mockito.ArgumentMatchers.eq(NOW));
    }

    @Test
    void learn_categoriaDoUsuario_aprende() {
        Category c = category(userId, true);

        service.learn(userId, "padaria", TransactionType.DEBIT, c.getId());

        verify(ruleRepository).insertIfAbsent(any(), any(), anyString(), any(), any());
    }

    @Test
    void learn_categoriaDeOutroUsuario_lancaNotFoundENaoAprende() {
        Category c = category(UUID.randomUUID(), true);

        assertThatThrownBy(() -> service.learn(userId, "padaria", TransactionType.DEBIT, c.getId())).isInstanceOf(NotFoundException.class);
        verify(ruleRepository, never()).insertIfAbsent(any(), any(), any(), any(), any());
    }

    @Test
    void learn_categoriaInexistente_lancaNotFound() {
        UUID id = UUID.randomUUID();
        when(categoryRepository.findById(id)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.learn(userId, "padaria", TransactionType.DEBIT, id)).isInstanceOf(NotFoundException.class);
    }

    @Test
    void learn_descricaoVaziaAposNormalizar_naoAprende() {
        Category c = category(null, true);

        service.learn(userId, "1234 5678", TransactionType.DEBIT, c.getId());

        verify(ruleRepository, never()).insertIfAbsent(any(), any(), any(), any(), any());
    }

    @Test
    void find_regraExistente_devolveCategoria() {
        Category c = category(null, true);
        rule("uber trip", c);

        assertThat(service.find(userId, "uber trip 9876")).contains(c);
    }

    @Test
    void find_semRegra_devolveVazio() {
        when(ruleRepository.findByUserIdAndDescriptionKey(userId, "x")).thenReturn(Optional.empty());

        assertThat(service.find(userId, "x")).isEmpty();
    }

    @Test
    void find_descricaoVazia_devolveVazioSemConsultar() {
        assertThat(service.find(userId, "123456")).isEmpty();
        verify(ruleRepository, never()).findByUserIdAndDescriptionKey(any(), any());
    }

    @Test
    void find_categoriaInativa_devolveVazio() {
        Category c = category(userId, false);
        rule("padaria", c);

        assertThat(service.find(userId, "padaria")).isEmpty();
    }

    @Test
    void learn_descricaoVaga_naoAprende() {
        Category c = category(null, true);

        for (String description : new String[]{"PIX enviado", "Pagamento", "Boleto", "Sem descri\u00e7\u00e3o"}) {
            service.learn(userId, description, TransactionType.DEBIT, c.getId());
        }

        verify(ruleRepository, never()).insertIfAbsent(any(), any(), any(), any(), any());
    }

    @Test
    void learn_categoriaOutros_naoAprende() {
        Category others = category(null, true);
        others.setId(Category.OTHERS_ID);
        when(categoryRepository.findById(Category.OTHERS_ID)).thenReturn(Optional.of(others));

        service.learn(userId, "netflix.com", TransactionType.DEBIT, Category.OTHERS_ID);

        verify(ruleRepository, never()).insertIfAbsent(any(), any(), any(), any(), any());
    }

    @Test
    void find_regraAntigaComOutros_devolveVazio() {
        Category others = category(null, true);
        others.setId(Category.OTHERS_ID);
        when(categoryRepository.findById(Category.OTHERS_ID)).thenReturn(Optional.of(others));
        rule("padaria", others);

        assertThat(service.find(userId, "padaria")).isEmpty();
    }

    @Test
    void find_regraAntigaDeDescricaoVaga_devolveVazioSemConsultar() {
        rule("pagamento", category(null, true));

        assertThat(service.find(userId, "Pagamento")).isEmpty();
        verify(ruleRepository, never()).findByUserIdAndDescriptionKey(any(), any());
    }

    @Test
    void learn_regraAutomaticaComOutraCategoria_desligaEMarcaConflitoSemTrocar() {
        Category health = category(null, true);
        Category leisure = category(null, true);
        for (UUID chosen : new UUID[]{leisure.getId(), others().getId()}) {
            CategoryRule rule = locked(health, TransactionType.DEBIT);

            service.learn(userId, "ACADEMIA X", TransactionType.DEBIT, chosen);

            assertThat(rule.getAutoType()).isNull();
            assertThat(rule.getConflictAt()).isEqualTo(NOW);
            assertThat(rule.getCategoryId()).isEqualTo(health.getId());
        }
    }

    @Test
    void learn_regraAutomaticaMesmaCategoriaOuOutroTipo_continuaAtiva() {
        Category health = category(null, true);
        CategoryRule rule = locked(health, TransactionType.DEBIT);

        service.learn(userId, "ACADEMIA X", TransactionType.DEBIT, health.getId());
        service.learn(userId, "ACADEMIA X", TransactionType.CREDIT, category(null, true).getId());

        assertThat(rule.getAutoType()).isEqualTo(TransactionType.DEBIT);
        assertThat(rule.getConflictAt()).isNull();
        assertThat(rule.getCategoryId()).isEqualTo(health.getId());
    }

    @Test
    void learn_sugestaoDivergente_atualizaEMarcaConflito() {
        Category health = category(null, true);
        health.setKind(CategoryKind.EXPENSE);
        Category leisure = category(null, true);
        CategoryRule rule = locked(health, null);

        service.learn(userId, "ACADEMIA X", TransactionType.DEBIT, leisure.getId());

        assertThat(rule.getCategoryId()).isEqualTo(leisure.getId());
        assertThat(rule.getConflictAt()).isEqualTo(NOW);
        assertThat(rule.getHits()).isEqualTo(2);
    }

    @Test
    void learn_sugestaoDeCategoriaIncompativelComOTipo_trocaSemConflito() {
        Category salary = category(null, true);
        salary.setKind(CategoryKind.INCOME);
        Category leisure = category(null, true);
        CategoryRule rule = locked(salary, null);

        service.learn(userId, "ACADEMIA X", TransactionType.DEBIT, leisure.getId());

        assertThat(rule.getCategoryId()).isEqualTo(leisure.getId());
        assertThat(rule.getConflictAt()).isNull();
    }

    @Test
    void learn_outrosEmSugestao_naoAlteraARegra() {
        Category health = category(null, true);
        CategoryRule rule = locked(health, null);

        service.learn(userId, "ACADEMIA X", TransactionType.DEBIT, others().getId());

        assertThat(rule.getCategoryId()).isEqualTo(health.getId());
        assertThat(rule.getConflictAt()).isNull();
    }

    @Test
    void learn_insercaoConcorrente_bloqueiaDeNovoEAplicaAEscolha() {
        Category health = category(null, true);
        Category leisure = category(null, true);
        CategoryRule rule = new CategoryRule();
        rule.setCategoryId(health.getId());
        rule.setAutoType(TransactionType.DEBIT);
        when(ruleRepository.lockByUserIdAndDescriptionKey(userId, "academia x"))
                .thenReturn(Optional.empty(), Optional.of(rule));
        when(ruleRepository.insertIfAbsent(any(), any(), anyString(), any(), any())).thenReturn(0);

        service.learn(userId, "ACADEMIA X", TransactionType.DEBIT, leisure.getId());

        assertThat(rule.getAutoType()).isNull();
        assertThat(rule.getCategoryId()).isEqualTo(health.getId());
    }

    @Test
    void pause_soDesligaARegraDoMesmoTipo() {
        CategoryRule rule = locked(category(null, true), TransactionType.DEBIT);

        service.pause(userId, "ACADEMIA X", TransactionType.CREDIT);
        assertThat(rule.getAutoType()).isEqualTo(TransactionType.DEBIT);

        service.pause(userId, "ACADEMIA X", TransactionType.DEBIT);
        assertThat(rule.getAutoType()).isNull();
        assertThat(rule.getConflictAt()).isEqualTo(NOW);
    }

    @Test
    void authorize_regraEmConflito_ligaComACategoriaELimpaOConflito() {
        Category leisure = category(null, true);
        CategoryRule rule = locked(category(null, true), null);
        rule.setConflictAt(NOW);

        CategoryRule out = service.authorize(userId, "ACADEMIA X", TransactionType.DEBIT, leisure.getId());

        assertThat(out).isSameAs(rule);
        assertThat(rule.getCategoryId()).isEqualTo(leisure.getId());
        assertThat(rule.getAutoType()).isEqualTo(TransactionType.DEBIT);
        assertThat(rule.getConflictAt()).isNull();
        verify(ruleRepository, never()).insertIfAbsent(any(), any(), any(), any(), any());
    }

    @Test
    void current_regraComOutrosOuDescricaoVaga_devolveVazio() {
        rule("padaria", others());
        rule("pagamento", category(null, true));

        assertThat(service.current(userId, "padaria")).isEmpty();
        assertThat(service.current(userId, "Pagamento")).isEmpty();
    }
}
