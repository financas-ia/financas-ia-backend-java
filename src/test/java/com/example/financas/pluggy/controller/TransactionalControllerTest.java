package com.example.financas.pluggy.controller;

import com.example.financas.shared.exception.NotFoundException;
import com.example.financas.shared.exception.RestExceptionHandle;
import com.example.financas.shared.exception.dto.BadRequestException;
import com.example.financas.pluggy.domain.dto.TransactionalCategoryAmountDTO;
import com.example.financas.pluggy.domain.dto.TransactionalCategoryAmountRequestDTO;
import com.example.financas.pluggy.domain.dto.TransactionsFilterDTO;
import com.example.financas.pluggy.domain.dto.TransactionsResponseDTO;
import com.example.financas.pluggy.service.TransactionsService;
import com.example.financas.user.domain.entity.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.core.MethodParameter;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class TransactionalControllerTest {

    @Mock
    private TransactionsService transactionsService;

    @InjectMocks
    private TransactionalController transactionalController;

    private MockMvc mockMvc;
    private User user;

    @BeforeEach
    void setup() {
        MockitoAnnotations.openMocks(this);
        user = new User();
        user.setId(UUID.randomUUID());

        HandlerMethodArgumentResolver userResolver = new HandlerMethodArgumentResolver() {
            @Override
            public boolean supportsParameter(MethodParameter parameter) {
                return User.class.equals(parameter.getParameterType());
            }

            @Override
            public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer mavContainer,
                                          NativeWebRequest webRequest, WebDataBinderFactory binderFactory) {
                return user;
            }
        };

        mockMvc = MockMvcBuilders.standaloneSetup(transactionalController)
                .setControllerAdvice(new RestExceptionHandle())
                .setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver(), userResolver)
                .build();
    }

    @Test
    void findById_existingTransaction_returnsOk() throws Exception {
        UUID id = UUID.randomUUID();
        TransactionsResponseDTO dto = new TransactionsResponseDTO(id, "p1", "Mercado",
                new BigDecimal("-10.00"), OffsetDateTime.parse("2026-03-01T00:00:00Z"), "Food", "DEBIT", "03/2026");
        when(transactionsService.findTransactionById(id, user)).thenReturn(dto);

        mockMvc.perform(get("/transactional/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id.toString()))
                .andExpect(jsonPath("$.description").value("Mercado"));
    }

    @Test
    void findById_notOwnerOrMissing_returnsNotFound() throws Exception {
        UUID id = UUID.randomUUID();
        when(transactionsService.findTransactionById(id, user)).thenThrow(new NotFoundException("nao encontrada"));

        mockMvc.perform(get("/transactional/{id}", id))
                .andExpect(status().isNotFound());
    }

    @Test
    void findById_invalidUuid_returnsBadRequest() throws Exception {
        mockMvc.perform(get("/transactional/{id}", "nao-e-uuid"))
                .andExpect(status().isBadRequest());
        verify(transactionsService, never()).findTransactionById(any(), any());
    }

    @Test
    void calculateSumAndAvg_validRequest_returnsOk() throws Exception {
        when(transactionsService.calculateAvgAndSUM(any(TransactionalCategoryAmountRequestDTO.class), eq(user)))
                .thenReturn(List.of(new TransactionalCategoryAmountDTO("Food", new BigDecimal("100.00"), new BigDecimal("33.33"))));

        mockMvc.perform(get("/transactional/calculate")
                        .param("category", "Food")
                        .param("startDate", "2026-01-01T00:00:00Z")
                        .param("endDate", "2026-03-31T00:00:00Z"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].category").value("Food"))
                .andExpect(jsonPath("$[0].AVG").value(33.33));
    }

    @Test
    void calculateSumAndAvg_userIdParam_isIgnored() throws Exception {
        when(transactionsService.calculateAvgAndSUM(any(TransactionalCategoryAmountRequestDTO.class), eq(user)))
                .thenReturn(List.of());

        mockMvc.perform(get("/transactional/calculate")
                        .param("userId", UUID.randomUUID().toString())
                        .param("category", "Food")
                        .param("startDate", "2026-01-01T00:00:00Z")
                        .param("endDate", "2026-03-31T00:00:00Z"))
                .andExpect(status().isOk());
        verify(transactionsService).calculateAvgAndSUM(any(TransactionalCategoryAmountRequestDTO.class), eq(user));
    }

    @Test
    void calculateSumAndAvg_missingStartDate_returnsBadRequest() throws Exception {
        mockMvc.perform(get("/transactional/calculate")
                        .param("category", "Food")
                        .param("endDate", "2026-03-31T00:00:00Z"))
                .andExpect(status().isBadRequest());
        verify(transactionsService, never()).calculateAvgAndSUM(any(), any());
    }

    @Test
    void calculateSumAndAvg_missingEndDate_returnsBadRequest() throws Exception {
        mockMvc.perform(get("/transactional/calculate")
                        .param("category", "Food")
                        .param("startDate", "2026-01-01T00:00:00Z"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void calculateSumAndAvg_missingCategory_returnsBadRequest() throws Exception {
        when(transactionsService.calculateAvgAndSUM(any(TransactionalCategoryAmountRequestDTO.class), eq(user)))
                .thenThrow(new BadRequestException("Informe ao menos uma categoria"));
        mockMvc.perform(get("/transactional/calculate")
                        .param("startDate", "2026-01-01T00:00:00Z")
                        .param("endDate", "2026-03-31T00:00:00Z"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void calculateSumAndAvg_categoryOfOtherUser_returnsNotFound() throws Exception {
        when(transactionsService.calculateAvgAndSUM(any(TransactionalCategoryAmountRequestDTO.class), eq(user)))
                .thenThrow(new NotFoundException("Categoria nao encontrada."));

        mockMvc.perform(get("/transactional/calculate")
                        .param("categoryId", UUID.randomUUID().toString())
                        .param("startDate", "2026-01-01T00:00:00Z")
                        .param("endDate", "2026-03-31T00:00:00Z"))
                .andExpect(status().isNotFound());
    }

    @Test
    void calculateSumAndAvg_invertedDates_returnsBadRequest() throws Exception {
        when(transactionsService.calculateAvgAndSUM(any(TransactionalCategoryAmountRequestDTO.class), eq(user)))
                .thenThrow(new BadRequestException("startDate must be before or equal to endDate"));

        mockMvc.perform(get("/transactional/calculate")
                        .param("category", "Food")
                        .param("startDate", "2026-04-01T00:00:00Z")
                        .param("endDate", "2026-03-31T00:00:00Z"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void findAllTransactions_userIdParam_isIgnored() throws Exception {
        when(transactionsService.findAllTransactions(any(), any(TransactionsFilterDTO.class), eq(user)))
                .thenReturn(new org.springframework.data.domain.PageImpl<>(List.of(), org.springframework.data.domain.PageRequest.of(0, 10), 0));

        mockMvc.perform(get("/transactional").param("userId", UUID.randomUUID().toString()))
                .andExpect(status().isOk());

        verify(transactionsService).findAllTransactions(any(), any(TransactionsFilterDTO.class), eq(user));
    }
}
