package com.example.financas.category.service;

import com.example.financas.category.domain.dto.AuthorizeCategoryRuleDTO;
import com.example.financas.category.domain.dto.CategoryRuleResponseDTO;
import com.example.financas.category.domain.entity.Category;
import com.example.financas.category.domain.entity.CategoryKind;
import com.example.financas.category.domain.entity.CategoryRule;
import com.example.financas.category.repository.CategoryRepository;
import com.example.financas.category.repository.CategoryRuleRepository;
import com.example.financas.pluggy.domain.entity.CardMovement;
import com.example.financas.pluggy.domain.entity.TransactionType;
import com.example.financas.pluggy.domain.entity.Transactions;
import com.example.financas.pluggy.repository.TransactionsRepository;
import com.example.financas.shared.exception.NotFoundException;
import com.example.financas.shared.exception.dto.BadRequestException;
import com.example.financas.user.domain.entity.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class CategoryRuleManagementServiceTest {

    private CategoryRuleService ruleService;
    private CategoryRuleRepository ruleRepository;
    private CategoryRepository categoryRepository;
    private TransactionsRepository transactionsRepository;
    private CategoryRuleManagementService service;
    private User user;
    private Category leisure;

    @BeforeEach
    void setup() {
        ruleService = mock(CategoryRuleService.class);
        ruleRepository = mock(CategoryRuleRepository.class);
        categoryRepository = mock(CategoryRepository.class);
        transactionsRepository = mock(TransactionsRepository.class);
        service = new CategoryRuleManagementService(ruleService, ruleRepository, categoryRepository,
                transactionsRepository, new DescriptionClassifier(List.of("mercado livre")));
        user = new User();
        user.setId(UUID.randomUUID());
        leisure = category(UUID.randomUUID(), null, CategoryKind.EXPENSE, true);
    }

    private Category category(UUID id, UUID owner, CategoryKind kind, boolean active) {
        Category c = new Category();
        c.setId(id);
        c.setOwnerId(owner);
        c.setName("Cat");
        c.setKind(kind);
        c.setActive(active);
        when(categoryRepository.findById(id)).thenReturn(Optional.of(c));
        return c;
    }

    private Transactions transaction(String description, String amount) {
        Transactions t = new Transactions();
        t.setId(UUID.randomUUID());
        t.setDescription(description);
        t.setAmount(new BigDecimal(amount));
        t.setType(new BigDecimal(amount).signum() < 0 ? "DEBIT" : "CREDIT");
        when(transactionsRepository.findByUserIdAndTransactionId(user.getId(), t.getId())).thenReturn(Optional.of(t));
        return t;
    }

    private CategoryRuleResponseDTO authorize(Transactions t, Category c) {
        return service.authorize(new AuthorizeCategoryRuleDTO(t.getId(), c.getId()), user);
    }

    @Test
    void authorize_descricaoETipoDaTransacao_ligaARegra() {
        Transactions t = transaction("NETFLIX.COM", "-10.00");
        CategoryRule rule = new CategoryRule();
        rule.setDescriptionKey("netflix com");
        rule.setCategoryId(leisure.getId());
        rule.setAutoType(TransactionType.DEBIT);
        when(ruleService.authorize(user.getId(), "NETFLIX.COM", TransactionType.DEBIT, leisure.getId()))
                .thenReturn(rule);

        CategoryRuleResponseDTO out = authorize(t, leisure);

        assertThat(out.auto()).isTrue();
        assertThat(out.type()).isEqualTo(TransactionType.DEBIT);
        assertThat(out.categoryName()).isEqualTo("Cat");
        assertThat(out.conflict()).isFalse();
        assertThat(out.categoryActive()).isTrue();
    }

    @Test
    void authorize_descricaoComCuidadoCartaoOuTransferenciaPropria_lancaBadRequest() {
        for (String description : new String[]{"Pagamento", "PIX ENVIADO MARIA SOUZA", "MERCADO LIVRE*LOJA"}) {
            Transactions t = transaction(description, "-10.00");
            assertThatThrownBy(() -> authorize(t, leisure)).isInstanceOf(BadRequestException.class);
        }
        Transactions refund = transaction("LOJA", "-10.00");
        refund.setCardMovement(CardMovement.BILL_PAYMENT);
        assertThatThrownBy(() -> authorize(refund, leisure)).isInstanceOf(BadRequestException.class);
        Transactions ownTransfer = transaction("APLICACAO", "-10.00");
        ownTransfer.setOwnTransfer(true);
        assertThatThrownBy(() -> authorize(ownTransfer, leisure)).isInstanceOf(BadRequestException.class);

        verifyNoInteractions(ruleService);
    }

    @Test
    void authorize_outrosInativaOuIncompativel_lancaBadRequest() {
        Transactions t = transaction("NETFLIX.COM", "-10.00");
        Category others = category(Category.OTHERS_ID, null, CategoryKind.BOTH, true);
        Category inactive = category(UUID.randomUUID(), user.getId(), CategoryKind.EXPENSE, false);
        Category income = category(UUID.randomUUID(), null, CategoryKind.INCOME, true);

        for (Category c : List.of(others, inactive, income)) {
            assertThatThrownBy(() -> authorize(t, c)).isInstanceOf(BadRequestException.class);
        }

        verifyNoInteractions(ruleService);
    }

    @Test
    void authorize_transacaoOuCategoriaDeOutroUsuario_lancaNotFound() {
        Transactions t = transaction("NETFLIX.COM", "-10.00");
        Category foreign = category(UUID.randomUUID(), UUID.randomUUID(), CategoryKind.EXPENSE, true);

        assertThatThrownBy(() -> authorize(t, foreign)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> service.authorize(
                new AuthorizeCategoryRuleDTO(UUID.randomUUID(), leisure.getId()), user))
                .isInstanceOf(NotFoundException.class);

        verifyNoInteractions(ruleService);
    }

    @Test
    void list_filtroAuto_usaOUsuarioAutenticadoEOrdemFixa() {
        CategoryRule rule = new CategoryRule();
        rule.setCategoryId(leisure.getId());
        when(ruleRepository.findByUserIdAndAutoTypeIsNull(eq(user.getId()), any()))
                .thenReturn(new PageImpl<>(List.of(rule)));
        when(categoryRepository.findAllById(List.of(leisure.getId()))).thenReturn(List.of(leisure));

        var page = service.list(false, PageRequest.of(0, 10, org.springframework.data.domain.Sort.by("x")), user);

        assertThat(page.getContent()).singleElement()
                .satisfies(r -> assertThat(r.categoryName()).isEqualTo("Cat"));
        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(ruleRepository).findByUserIdAndAutoTypeIsNull(eq(user.getId()), pageable.capture());
        assertThat(pageable.getValue().getSort().getOrderFor("descriptionKey")).isNotNull();
        assertThat(pageable.getValue().getSort().getOrderFor("x")).isNull();
    }

    @Test
    void list_regraComCategoriaInativa_informaCategoryActiveFalse() {
        Category inactive = category(UUID.randomUUID(), user.getId(), CategoryKind.EXPENSE, false);
        CategoryRule rule = new CategoryRule();
        rule.setCategoryId(inactive.getId());
        rule.setAutoType(TransactionType.DEBIT);
        when(ruleRepository.findByUserId(eq(user.getId()), any())).thenReturn(new PageImpl<>(List.of(rule)));
        when(categoryRepository.findAllById(List.of(inactive.getId()))).thenReturn(List.of(inactive));

        var page = service.list(null, PageRequest.of(0, 10), user);

        assertThat(page.getContent()).singleElement().satisfies(r -> {
            assertThat(r.auto()).isTrue();
            assertThat(r.categoryActive()).isFalse();
        });
        verify(categoryRepository, never()).findById(any());
    }

    @Test
    void delete_regraInexistenteOuDeOutroUsuario_lancaNotFound() {
        UUID id = UUID.randomUUID();
        when(ruleRepository.deleteByIdAndUserId(id, user.getId())).thenReturn(0);

        assertThatThrownBy(() -> service.delete(id, user)).isInstanceOf(NotFoundException.class);
    }
}
