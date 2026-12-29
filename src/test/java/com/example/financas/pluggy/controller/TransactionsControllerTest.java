package com.example.financas.pluggy.controller;

import com.example.financas.pluggy.domain.dto.TransactionDetailDTO;
import com.example.financas.pluggy.domain.entity.TransactionSource;
import com.example.financas.pluggy.service.TransactionCrudService;
import com.example.financas.shared.exception.NotFoundException;
import com.example.financas.shared.exception.RestExceptionHandle;
import com.example.financas.shared.exception.dto.BadRequestException;
import com.example.financas.user.domain.entity.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class TransactionsControllerTest {

    @Mock
    private TransactionCrudService service;
    @Mock
    private com.example.financas.pluggy.service.TransactionCategorizationService categorizationService;
    @InjectMocks
    private TransactionsController controller;

    private MockMvc mockMvc;
    private final UUID cat = UUID.randomUUID();

    @BeforeEach
    void setup() {
        MockitoAnnotations.openMocks(this);
        User user = new User();
        user.setId(UUID.randomUUID());
        HandlerMethodArgumentResolver userResolver = new HandlerMethodArgumentResolver() {
            @Override
            public boolean supportsParameter(MethodParameter p) {
                return User.class.equals(p.getParameterType());
            }

            @Override
            public Object resolveArgument(MethodParameter p, ModelAndViewContainer m, NativeWebRequest r, WebDataBinderFactory b) {
                return user;
            }
        };
        mockMvc = MockMvcBuilders.standaloneSetup(controller).setControllerAdvice(new RestExceptionHandle())
                .setCustomArgumentResolvers(userResolver, new org.springframework.data.web.PageableHandlerMethodArgumentResolver()).build();
    }

    private TransactionDetailDTO detail() {
        return new TransactionDetailDTO(UUID.randomUUID(), "Mercado", new BigDecimal("-10.00"), "DEBIT",
                OffsetDateTime.parse("2026-12-01T00:00:00Z"), "12/2026", TransactionSource.MANUAL, cat, "Cat", false, null,
                com.example.financas.pluggy.domain.dto.TransactionCountsAs.EXPENSE, false);
    }

    private String body(String amount) {
        return "{\"description\":\"Mercado\",\"amount\":" + amount + ",\"type\":\"DEBIT\",\"date\":\"2026-12-01T10:00:00Z\",\"categoryId\":\"" + cat + "\"}";
    }

    @Test
    void create_valido_retorna201() throws Exception {
        when(service.create(any(), any())).thenReturn(detail());

        mockMvc.perform(post("/transactions").contentType(MediaType.APPLICATION_JSON).content(body("10.50")))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.source").value("MANUAL"))
                .andExpect(jsonPath("$.countsAs").value("EXPENSE"));
    }

    @Test
    void create_valorZeroNegativoOuTresCasas_retorna400() throws Exception {
        for (String amount : new String[]{"0", "-5", "1.234"}) {
            mockMvc.perform(post("/transactions").contentType(MediaType.APPLICATION_JSON).content(body(amount)))
                    .andExpect(status().isBadRequest());
        }
        verify(service, never()).create(any(), any());
    }

    @Test
    void create_camposObrigatoriosAusentesOuDescricaoVazia_retorna400() throws Exception {
        mockMvc.perform(post("/transactions").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/transactions").contentType(MediaType.APPLICATION_JSON)
                .content(body("1").replace("\"Mercado\"", "\"  \""))).andExpect(status().isBadRequest());
    }

    @Test
    void create_categoriaDeOutroUsuario_retorna404() throws Exception {
        when(service.create(any(), any())).thenThrow(new NotFoundException("nf"));

        mockMvc.perform(post("/transactions").contentType(MediaType.APPLICATION_JSON).content(body("1")))
                .andExpect(status().isNotFound());
    }

    @Test
    void update_regraDeNegocioViolada_retorna400() throws Exception {
        when(service.update(any(), any(), any())).thenThrow(new BadRequestException("x"));

        mockMvc.perform(patch("/transactions/" + UUID.randomUUID()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"description\":\"x\"}")).andExpect(status().isBadRequest());
    }

    @Test
    void update_ok_retorna200() throws Exception {
        when(service.update(any(), any(), any())).thenReturn(detail());

        mockMvc.perform(patch("/transactions/" + UUID.randomUUID()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"amount\":5}")).andExpect(status().isOk());
    }

    @Test
    void update_valorNegativo_retorna400() throws Exception {
        mockMvc.perform(patch("/transactions/" + UUID.randomUUID()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"amount\":-5}")).andExpect(status().isBadRequest());
    }

    @Test
    void delete_ok_retorna204() throws Exception {
        mockMvc.perform(delete("/transactions/" + UUID.randomUUID())).andExpect(status().isNoContent());
    }

    @Test
    void delete_deOutroUsuario_retorna404() throws Exception {
        doThrow(new NotFoundException("nf")).when(service).delete(any(), any());

        mockMvc.perform(delete("/transactions/" + UUID.randomUUID())).andExpect(status().isNotFound());
    }

    @Test
    void findById_naoEncontrada_retorna404() throws Exception {
        when(service.findById(any(), any())).thenThrow(new NotFoundException("nf"));

        mockMvc.perform(get("/transactions/" + UUID.randomUUID())).andExpect(status().isNotFound());
    }

    @Test
    void findById_idInvalido_retorna400() throws Exception {
        mockMvc.perform(get("/transactions/abc")).andExpect(status().isBadRequest());
    }

    @Test
    void list_semFiltros_retorna200EPassaFiltroVazio() throws Exception {
        when(service.list(any(), any(), any())).thenReturn(new org.springframework.data.domain.PageImpl<>(java.util.List.of(detail()), org.springframework.data.domain.PageRequest.of(0, 20), 1));

        mockMvc.perform(get("/transactions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].description").value("Mercado"));
    }

    @Test
    void list_comFiltros_bindaParametros() throws Exception {
        when(service.list(any(), any(), any())).thenReturn(new org.springframework.data.domain.PageImpl<>(java.util.List.of(), org.springframework.data.domain.PageRequest.of(0, 20), 0));
        org.mockito.ArgumentCaptor<com.example.financas.pluggy.domain.dto.TransactionListFilterDTO> cap =
                org.mockito.ArgumentCaptor.forClass(com.example.financas.pluggy.domain.dto.TransactionListFilterDTO.class);

        mockMvc.perform(get("/transactions").param("startDate", "2026-01-01").param("endDate", "2026-01-31")
                        .param("type", "DEBIT").param("source", "MANUAL").param("minAmount", "10.50")
                        .param("categoryId", cat.toString()).param("search", "mer")
                        .param("userId", UUID.randomUUID().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isEmpty());

        verify(service).list(cap.capture(), any(), any());
        assertThat(cap.getValue().startDate()).isEqualTo(java.time.LocalDate.of(2026, 1, 1));
        assertThat(cap.getValue().type()).isEqualTo(com.example.financas.pluggy.domain.entity.TransactionType.DEBIT);
        assertThat(cap.getValue().categoryId()).containsExactly(cat);
        assertThat(cap.getValue().minAmount()).isEqualByComparingTo("10.50");
    }

    @Test
    void list_tipoInvalido_retorna400() throws Exception {
        mockMvc.perform(get("/transactions").param("type", "XYZ")).andExpect(status().isBadRequest());
    }

    @Test
    void list_dataMalformada_retorna400() throws Exception {
        mockMvc.perform(get("/transactions").param("startDate", "ontem")).andExpect(status().isBadRequest());
    }

    @Test
    void list_filtroInvalidoNoService_retorna400() throws Exception {
        when(service.list(any(), any(), any())).thenThrow(new BadRequestException("min > max"));

        mockMvc.perform(get("/transactions").param("minAmount", "9").param("maxAmount", "1"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void list_categoriaDeOutroUsuario_retorna404() throws Exception {
        when(service.list(any(), any(), any())).thenThrow(new NotFoundException("Categoria nao encontrada."));

        mockMvc.perform(get("/transactions").param("categoryId", cat.toString())).andExpect(status().isNotFound());
    }

    private String categorizeBody(String ids) {
        return "{\"assignments\":[{\"categoryId\":\"" + cat + "\",\"transactionIds\":[" + ids + "]}]}";
    }

    @Test
    void similar_ok_retorna200ComCautionEItens() throws Exception {
        UUID id = UUID.randomUUID();
        when(categorizationService.findSimilar(org.mockito.ArgumentMatchers.eq(id), any())).thenReturn(
                new com.example.financas.pluggy.domain.dto.SimilarTransactionsResponseDTO(1, false, false,
                        com.example.financas.category.service.CautionReason.MARKETPLACE,
                        java.util.List.of(new com.example.financas.pluggy.domain.dto.SimilarTransactionDTO(id,
                                OffsetDateTime.parse("2026-12-01T00:00:00Z"), new BigDecimal("-10.00"), "Amazon", "Conta")),
                        new com.example.financas.pluggy.domain.dto.AutoApplyDTO(false,
                                com.example.financas.category.service.CautionReason.MARKETPLACE, null)));

        mockMvc.perform(get("/transactions/" + id + "/similar"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.preselected").value(false))
                .andExpect(jsonPath("$.caution").value("MARKETPLACE"))
                .andExpect(jsonPath("$.autoApply.eligible").value(false))
                .andExpect(jsonPath("$.items[0].account").value("Conta"));
    }

    @Test
    void similar_deOutroUsuario_retorna404() throws Exception {
        when(categorizationService.findSimilar(any(), any())).thenThrow(new NotFoundException("nf"));

        mockMvc.perform(get("/transactions/" + UUID.randomUUID() + "/similar")).andExpect(status().isNotFound());
    }

    @Test
    void categorize_ok_retorna200() throws Exception {
        UUID id = UUID.randomUUID();
        when(categorizationService.categorize(any(), any())).thenReturn(
                new com.example.financas.pluggy.domain.dto.CategorizeResponseDTO(1, 0, java.util.List.of(id)));

        mockMvc.perform(post("/transactions/categorize").contentType(MediaType.APPLICATION_JSON)
                        .content(categorizeBody("\"" + id + "\"")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.applied").value(1))
                .andExpect(jsonPath("$.appliedIds[0]").value(id.toString()));
    }

    @Test
    void categorize_entradaInvalida_retorna400() throws Exception {
        String tooMany = java.util.stream.Stream.generate(() -> "\"" + UUID.randomUUID() + "\"")
                .limit(501).collect(java.util.stream.Collectors.joining(","));
        String[] bodies = {"{}", "{\"assignments\":[]}", "{\"assignments\":[null]}", categorizeBody(""),
                categorizeBody("null"), categorizeBody(tooMany),
                "{\"assignments\":[{\"transactionIds\":[\"" + UUID.randomUUID() + "\"]}]}"};
        for (String content : bodies) {
            mockMvc.perform(post("/transactions/categorize").contentType(MediaType.APPLICATION_JSON).content(content))
                    .andExpect(status().isBadRequest());
        }
        verify(categorizationService, never()).categorize(any(), any());
    }

    @Test
    void categorize_idDeOutroUsuario_retorna404() throws Exception {
        when(categorizationService.categorize(any(), any())).thenThrow(new NotFoundException("nf"));

        mockMvc.perform(post("/transactions/categorize").contentType(MediaType.APPLICATION_JSON)
                .content(categorizeBody("\"" + UUID.randomUUID() + "\""))).andExpect(status().isNotFound());
    }

    @Test
    void undo_ok_retorna200() throws Exception {
        UUID id = UUID.randomUUID();
        when(categorizationService.undo(any(), any())).thenReturn(
                new com.example.financas.pluggy.domain.dto.CategorizeResponseDTO(1, 0, java.util.List.of(id)));

        mockMvc.perform(post("/transactions/categorize/undo").contentType(MediaType.APPLICATION_JSON)
                        .content(categorizeBody("\"" + id + "\"")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.applied").value(1));
    }

    @Test
    void undo_entradaInvalida400_eDeOutroUsuario404() throws Exception {
        mockMvc.perform(post("/transactions/categorize/undo").contentType(MediaType.APPLICATION_JSON)
                .content(categorizeBody(""))).andExpect(status().isBadRequest());
        when(categorizationService.undo(any(), any())).thenThrow(new NotFoundException("nf"));

        mockMvc.perform(post("/transactions/categorize/undo").contentType(MediaType.APPLICATION_JSON)
                .content(categorizeBody("\"" + UUID.randomUUID() + "\""))).andExpect(status().isNotFound());
    }
}
