package com.example.financas.pluggy.controller;

import com.example.financas.pluggy.domain.dto.UncategorizedGroupsDTO;
import com.example.financas.pluggy.domain.dto.UncategorizedSuggestionsDTO;
import com.example.financas.pluggy.service.UncategorizedReviewService;
import com.example.financas.shared.exception.NotFoundException;
import com.example.financas.shared.exception.RestExceptionHandle;
import com.example.financas.shared.exception.TooManyRequestsException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import org.springframework.http.MediaType;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class UncategorizedTransactionsControllerTest {

    private UncategorizedReviewService service;
    private MockMvc mockMvc;

    @BeforeEach
    void setup() {
        service = mock(UncategorizedReviewService.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new UncategorizedTransactionsController(service))
                .setControllerAdvice(new RestExceptionHandle())
                .setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver(),
                        new AuthenticationPrincipalArgumentResolver())
                .build();
    }

    private static String body(String ids) {
        return "{\"sampleTransactionIds\":[" + ids + "]}";
    }

    private static String quoted(UUID id) {
        return "\"" + id + "\"";
    }

    @Test
    void groups_ok_retorna200ComTruncated() throws Exception {
        when(service.groups(any(), any())).thenReturn(new UncategorizedGroupsDTO(List.of(), 0, 20, 0, 0, true));

        mockMvc.perform(get("/transactions/uncategorized/groups"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isEmpty())
                .andExpect(jsonPath("$.truncated").value(true));
    }

    @Test
    void suggestions_ok_retorna200() throws Exception {
        UUID id = UUID.randomUUID();
        when(service.suggest(any(), any())).thenReturn(new UncategorizedSuggestionsDTO(
                List.of(new UncategorizedSuggestionsDTO.Item(id, null)), false));

        mockMvc.perform(post("/transactions/uncategorized/suggestions").contentType(MediaType.APPLICATION_JSON)
                        .content(body(quoted(id))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.aiAvailable").value(false))
                .andExpect(jsonPath("$.suggestions[0].sampleTransactionId").value(id.toString()));
    }

    @Test
    void suggestions_entradaInvalida_retorna400() throws Exception {
        String tooMany = Stream.generate(() -> quoted(UUID.randomUUID())).limit(31).collect(Collectors.joining(","));
        for (String content : new String[]{"{}", "{\"sampleTransactionIds\":null}", body(""), body("null"),
                body(tooMany)}) {
            mockMvc.perform(post("/transactions/uncategorized/suggestions").contentType(MediaType.APPLICATION_JSON)
                    .content(content)).andExpect(status().isBadRequest());
        }
        verifyNoInteractions(service);
    }

    @Test
    void suggestions_deOutroUsuario404_eCotaExcedida429() throws Exception {
        when(service.suggest(any(), any()))
                .thenThrow(new NotFoundException("nf"))
                .thenThrow(new TooManyRequestsException("limite", 42));
        String content = body(quoted(UUID.randomUUID()));

        mockMvc.perform(post("/transactions/uncategorized/suggestions").contentType(MediaType.APPLICATION_JSON)
                .content(content)).andExpect(status().isNotFound());
        mockMvc.perform(post("/transactions/uncategorized/suggestions").contentType(MediaType.APPLICATION_JSON)
                        .content(content))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "42"));
    }
}
