package com.example.financas.report.controller;

import com.example.financas.report.domain.dto.ExpenseReportCategoryDTO;
import com.example.financas.report.domain.dto.ExpenseReportResponseDTO;
import com.example.financas.report.domain.dto.ExpenseReportStatus;
import com.example.financas.report.service.ExpenseReportService;
import com.example.financas.shared.exception.RestExceptionHandle;
import com.example.financas.shared.exception.dto.BadRequestException;
import com.example.financas.user.domain.entity.User;
import com.example.financas.user.domain.enums.RoleUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.core.MethodParameter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ExpenseReportControllerTest {

    @Mock
    private ExpenseReportService expenseReportService;

    @InjectMocks
    private ExpenseReportController controller;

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
                .setCustomArgumentResolvers(userResolver)
                .build();
    }

    private static ExpenseReportResponseDTO report(String month) {
        BigDecimal zero = new BigDecimal("0.00");
        return new ExpenseReportResponseDTO(month, ExpenseReportStatus.CLOSED, true,
                new BigDecimal("70.00"), new BigDecimal("200.00"), new BigDecimal("130.00"), null,
                new BigDecimal("-30.00"), zero, zero,
                List.of(new ExpenseReportCategoryDTO(UUID.randomUUID(), "Compras",
                        new BigDecimal("100.00"), new BigDecimal("142.86"))),
                List.of(new ExpenseReportCategoryDTO(UUID.randomUUID(), "Salário",
                        new BigDecimal("200.00"), new BigDecimal("100.00"))));
    }

    @Test
    void getMonthlyReport_validMonth_returnsOkWithReport() throws Exception {
        when(expenseReportService.monthlyReport("2026-11", user)).thenReturn(report("2026-11"));

        mockMvc.perform(get("/reports/expenses").param("month", "2026-11"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.month").value("2026-11"))
                .andExpect(jsonPath("$.status").value("CLOSED"))
                .andExpect(jsonPath("$.hasData").value(true))
                .andExpect(jsonPath("$.totalExpenses").value(70.00))
                .andExpect(jsonPath("$.totalIncome").value(200.00))
                .andExpect(jsonPath("$.balance").value(130.00))
                .andExpect(jsonPath("$.monthBudget").doesNotExist())
                .andExpect(jsonPath("$.refundAdjustment").value(-30.00))
                .andExpect(jsonPath("$.expenseCategories[0].categoryName").value("Compras"))
                .andExpect(jsonPath("$.incomeCategories[0].categoryName").value("Salário"));
    }

    @Test
    void getMonthlyReport_withoutMonth_passesNullAndAuthenticatedUser() throws Exception {
        when(expenseReportService.monthlyReport(null, user)).thenReturn(report("2026-12"));

        mockMvc.perform(get("/reports/expenses"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.month").value("2026-12"));
        verify(expenseReportService).monthlyReport(null, user);
    }

    @Test
    void getMonthlyReport_adminSendingUserId_usesOnlyAuthenticatedUser() throws Exception {
        user.setRole(RoleUser.ADMIN);
        when(expenseReportService.monthlyReport("2026-11", user)).thenReturn(report("2026-11"));

        mockMvc.perform(get("/reports/expenses").param("month", "2026-11")
                        .param("userId", UUID.randomUUID().toString()))
                .andExpect(status().isOk());
        verify(expenseReportService).monthlyReport("2026-11", user);
    }

    @Test
    void getMonthlyReport_invalidMonth_returnsBadRequest() throws Exception {
        when(expenseReportService.monthlyReport("2026-13", user))
                .thenThrow(new BadRequestException("month deve estar no formato yyyy-MM"));

        mockMvc.perform(get("/reports/expenses").param("month", "2026-13"))
                .andExpect(status().isBadRequest());
    }
}
