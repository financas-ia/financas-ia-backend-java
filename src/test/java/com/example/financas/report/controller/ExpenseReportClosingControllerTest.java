package com.example.financas.report.controller;

import com.example.financas.report.domain.dto.ExpenseReportClosingResponseDTO;
import com.example.financas.report.domain.dto.ExpenseReportClosingSummaryDTO;
import com.example.financas.report.domain.dto.ExpenseReportTotalsDTO;
import com.example.financas.report.service.ExpenseReportClosingService;
import com.example.financas.shared.exception.ConflictException;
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
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ExpenseReportClosingControllerTest {

    @Mock
    private ExpenseReportClosingService closingService;

    @InjectMocks
    private ExpenseReportClosingController controller;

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
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new RestExceptionHandle())
                .setCustomArgumentResolvers(userResolver, new PageableHandlerMethodArgumentResolver())
                .build();
    }

    private static ExpenseReportClosingResponseDTO closing(boolean outdated) {
        BigDecimal zero = new BigDecimal("0.00");
        BigDecimal total = new BigDecimal("100.00");
        return new ExpenseReportClosingResponseDTO("2026-11", total, zero, total.negate(), null, zero, zero, zero,
                List.of(), List.of(), 1, Instant.parse("2026-12-05T08:00:00Z"), null, outdated,
                outdated ? new ExpenseReportTotalsDTO(new BigDecimal("150.00"), zero, new BigDecimal("-150.00"), null)
                        : null);
    }

    @Test
    void generate_newClosing_returnsCreated() throws Exception {
        when(closingService.generate("2026-11", user))
                .thenReturn(new ExpenseReportClosingService.ClosingResult(true, closing(false)));

        mockMvc.perform(post("/reports/expenses/2026-11/closing").param("userId", UUID.randomUUID().toString()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.month").value("2026-11"))
                .andExpect(jsonPath("$.totalExpenses").value(100.00))
                .andExpect(jsonPath("$.outdated").value(false));
    }

    @Test
    void generate_redo_returnsOk() throws Exception {
        when(closingService.generate("2026-11", user))
                .thenReturn(new ExpenseReportClosingService.ClosingResult(false, closing(false)));

        mockMvc.perform(post("/reports/expenses/2026-11/closing")).andExpect(status().isOk());
    }

    @Test
    void generate_currentMonth_returnsBadRequest() throws Exception {
        when(closingService.generate("2026-12", user)).thenThrow(new BadRequestException("mês atual"));

        mockMvc.perform(post("/reports/expenses/2026-12/closing")).andExpect(status().isBadRequest());
    }

    @Test
    void generate_emptyMonth_returnsConflict() throws Exception {
        when(closingService.generate("2026-10", user)).thenThrow(new ConflictException("sem lançamentos"));

        mockMvc.perform(post("/reports/expenses/2026-10/closing")).andExpect(status().isConflict());
    }

    @Test
    void find_outdated_returnsCurrentTotals() throws Exception {
        when(closingService.find("2026-11", user)).thenReturn(closing(true));

        mockMvc.perform(get("/reports/expenses/2026-11/closing"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outdated").value(true))
                .andExpect(jsonPath("$.currentTotals.totalExpenses").value(150.00));
    }

    @Test
    void find_missing_returnsNotFound() throws Exception {
        when(closingService.find("2026-09", user)).thenThrow(new NotFoundException("Fechamento não encontrado"));

        mockMvc.perform(get("/reports/expenses/2026-09/closing")).andExpect(status().isNotFound());
    }

    @Test
    void list_defaultPage_returnsSummaries() throws Exception {
        ExpenseReportClosingSummaryDTO summary = new ExpenseReportClosingSummaryDTO("2026-11",
                new BigDecimal("100.00"), new BigDecimal("0.00"), new BigDecimal("-100.00"), null,
                Instant.parse("2026-12-05T08:00:00Z"), null);
        when(closingService.list(eq(user), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(summary), PageRequest.of(0, 12), 1));

        mockMvc.perform(get("/reports/expenses/closings"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].month").value("2026-11"));
    }
}
