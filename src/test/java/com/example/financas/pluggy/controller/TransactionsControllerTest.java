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
                .setCustomArgumentResolvers(userResolver).build();
    }

    private TransactionDetailDTO detail() {
        return new TransactionDetailDTO(UUID.randomUUID(), "Mercado", new BigDecimal("-10.00"), "DEBIT",
                OffsetDateTime.parse("2026-12-01T00:00:00Z"), "12/2026", TransactionSource.MANUAL, cat, "Cat", false, null);
    }

    private String body(String amount) {
        return "{\"description\":\"Mercado\",\"amount\":" + amount + ",\"type\":\"DEBIT\",\"date\":\"2026-12-01T10:00:00Z\",\"categoryId\":\"" + cat + "\"}";
    }

    @Test
    void create_valido_retorna201() throws Exception {
        when(service.create(any(), any())).thenReturn(detail());

        mockMvc.perform(post("/transactions").contentType(MediaType.APPLICATION_JSON).content(body("10.50")))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.source").value("MANUAL"));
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
}
