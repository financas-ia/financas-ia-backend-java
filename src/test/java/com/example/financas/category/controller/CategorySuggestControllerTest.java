package com.example.financas.category.controller;

import com.example.financas.category.service.CategorizationService;
import com.example.financas.category.service.CategorySuggestion;
import com.example.financas.pluggy.domain.entity.TransactionType;
import com.example.financas.shared.exception.RestExceptionHandle;
import com.example.financas.shared.exception.TooManyRequestsException;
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

import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class CategorySuggestControllerTest {

    @Mock
    private CategorizationService service;
    @InjectMocks
    private CategorySuggestController controller;

    private MockMvc mockMvc;
    private User user;

    @BeforeEach
    void setup() {
        MockitoAnnotations.openMocks(this);
        user = new User();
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

    @Test
    void suggest_comSugestao_retorna200ComCategoriaEOrigem() throws Exception {
        UUID id = UUID.randomUUID();
        when(service.suggest(user.getId(), "racao", TransactionType.DEBIT))
                .thenReturn(Optional.of(new CategorySuggestion(id, "Pets", CategorySuggestion.Source.AI)));

        mockMvc.perform(post("/categories/suggest").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"description\":\"racao\",\"amount\":10.50,\"type\":\"DEBIT\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.suggestion.categoryId").value(id.toString()))
                .andExpect(jsonPath("$.suggestion.categoryName").value("Pets"))
                .andExpect(jsonPath("$.suggestion.source").value("AI"));
    }

    @Test
    void suggest_semSugestao_retorna200ComSuggestionNulo() throws Exception {
        when(service.suggest(any(), any(), any())).thenReturn(Optional.empty());

        mockMvc.perform(post("/categories/suggest").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"description\":\"xyz\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.suggestion").value((Object) null));
    }

    @Test
    void suggest_descricaoVaziaOuLonga_retorna400() throws Exception {
        mockMvc.perform(post("/categories/suggest").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"description\":\"  \"}")).andExpect(status().isBadRequest());
        mockMvc.perform(post("/categories/suggest").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"description\":\"" + "a".repeat(201) + "\"}")).andExpect(status().isBadRequest());
        mockMvc.perform(post("/categories/suggest").contentType(MediaType.APPLICATION_JSON)
                        .content("{}")).andExpect(status().isBadRequest());
        verify(service, never()).suggest(any(), any(), any());
    }

    @Test
    void suggest_limiteExcedido_retorna429ComRetryAfter() throws Exception {
        when(service.suggest(any(), any(), any())).thenThrow(new TooManyRequestsException("limite", 42));

        mockMvc.perform(post("/categories/suggest").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"description\":\"racao\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "42"));
    }
}
