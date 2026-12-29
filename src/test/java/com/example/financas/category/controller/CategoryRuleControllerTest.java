package com.example.financas.category.controller;

import com.example.financas.category.domain.dto.CategoryRuleResponseDTO;
import com.example.financas.category.service.CategoryRuleManagementService;
import com.example.financas.pluggy.domain.entity.TransactionType;
import com.example.financas.shared.exception.NotFoundException;
import com.example.financas.shared.exception.RestExceptionHandle;
import com.example.financas.user.domain.entity.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class CategoryRuleControllerTest {

    private CategoryRuleManagementService service;
    private MockMvc mockMvc;

    @BeforeEach
    void setup() {
        service = mock(CategoryRuleManagementService.class);
        User user = new User();
        user.setId(UUID.randomUUID());
        HandlerMethodArgumentResolver userResolver = new HandlerMethodArgumentResolver() {
            @Override
            public boolean supportsParameter(MethodParameter p) {
                return User.class.equals(p.getParameterType());
            }

            @Override
            public Object resolveArgument(MethodParameter p, ModelAndViewContainer m, NativeWebRequest r,
                                          WebDataBinderFactory b) {
                return user;
            }
        };
        mockMvc = MockMvcBuilders.standaloneSetup(new CategoryRuleController(service))
                .setControllerAdvice(new RestExceptionHandle())
                .setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver(), userResolver).build();
    }

    private static CategoryRuleResponseDTO dto() {
        return new CategoryRuleResponseDTO(UUID.randomUUID(), "netflix com", UUID.randomUUID(), "Lazer",
                TransactionType.DEBIT, true, false, true);
    }

    @Test
    void authorize_ok_retorna200() throws Exception {
        when(service.authorize(any(), any())).thenReturn(dto());

        mockMvc.perform(post("/categories/rules").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"transactionId\":\"" + UUID.randomUUID() + "\",\"categoryId\":\""
                                + UUID.randomUUID() + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.auto").value(true))
                .andExpect(jsonPath("$.type").value("DEBIT"));
    }

    @Test
    void authorize_semCampos_retorna400() throws Exception {
        mockMvc.perform(post("/categories/rules").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(service);
    }

    @Test
    void list_semFiltro_retornaPagina() throws Exception {
        when(service.list(isNull(), any(), any()))
                .thenReturn(new PageImpl<>(List.of(dto()), PageRequest.of(0, 20), 1));

        mockMvc.perform(get("/categories/rules")).andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].description").value("netflix com"))
                .andExpect(jsonPath("$.content[0].categoryActive").value(true));
    }

    @Test
    void delete_ok_retorna204() throws Exception {
        mockMvc.perform(delete("/categories/rules/" + UUID.randomUUID())).andExpect(status().isNoContent());
    }

    @Test
    void delete_regraDeOutroUsuario_retorna404() throws Exception {
        UUID id = UUID.randomUUID();
        doThrow(new NotFoundException("Regra nao encontrada.")).when(service).delete(eq(id), any());

        mockMvc.perform(delete("/categories/rules/" + id)).andExpect(status().isNotFound());
    }
}
