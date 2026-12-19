package com.example.financas.pluggy.controller;

import com.example.financas.shared.exception.NotFoundException;
import com.example.financas.shared.exception.RestExceptionHandle;
import com.example.financas.pluggy.domain.dto.BudgetFilterDTO;
import com.example.financas.pluggy.domain.dto.BudgetResponseDTO;
import com.example.financas.pluggy.domain.dto.DefineBudgetDTO;
import com.example.financas.pluggy.domain.entity.Budget;
import com.example.financas.pluggy.service.BudgetService;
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
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class BudgetControllerTest {

    @Mock
    private BudgetService budgetService;

    @InjectMocks
    private BudgetController budgetController;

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

        mockMvc = MockMvcBuilders.standaloneSetup(budgetController)
                .setControllerAdvice(new RestExceptionHandle())
                .setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver(), userResolver)
                .build();
    }

    @Test
    void findById_ownBudget_returnsOk() throws Exception {
        UUID id = UUID.randomUUID();
        Budget budget = new Budget();
        budget.setId(id);
        budget.setMonthYear("03/2026");
        budget.setMonthBudget(new BigDecimal("500.00"));
        budget.setMonthForecast(BigDecimal.ZERO);
        budget.setMonthExpenses(BigDecimal.ZERO);
        budget.setExpectedReturns(BigDecimal.ZERO);
        when(budgetService.findById(id, user)).thenReturn(new BudgetResponseDTO(budget));

        mockMvc.perform(get("/budget/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id.toString()))
                .andExpect(jsonPath("$.monthYear").value("03/2026"));
    }

    @Test
    void findById_notOwnerOrMissing_returnsNotFound() throws Exception {
        UUID id = UUID.randomUUID();
        when(budgetService.findById(id, user)).thenThrow(new NotFoundException("Not Found budget"));

        mockMvc.perform(get("/budget/{id}", id))
                .andExpect(status().isNotFound());
    }

    @Test
    void findById_invalidUuid_returnsBadRequest() throws Exception {
        mockMvc.perform(get("/budget/{id}", "nao-e-uuid"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void defineBudget_idInBody_isIgnoredAndUsesAuthenticatedUser() throws Exception {
        Budget budget = new Budget();
        budget.setId(UUID.randomUUID());
        budget.setMonthYear("03/2026");
        budget.setMonthBudget(new BigDecimal("500.00"));
        budget.setMonthForecast(BigDecimal.ZERO);
        budget.setMonthExpenses(BigDecimal.ZERO);
        budget.setExpectedReturns(BigDecimal.ZERO);
        when(budgetService.defineBudget(any(DefineBudgetDTO.class), eq(user))).thenReturn(new BudgetResponseDTO(budget));

        mockMvc.perform(post("/budget")
                        .contentType("application/json")
                        .content("{\"id\":\"" + UUID.randomUUID() + "\",\"budget\":500.00}"))
                .andExpect(status().isOk());

        verify(budgetService).defineBudget(any(DefineBudgetDTO.class), eq(user));
    }

    @Test
    void defineBudget_missingBudget_returnsBadRequest() throws Exception {
        mockMvc.perform(post("/budget")
                        .contentType("application/json")
                        .content("{}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void findBudgets_userIdParam_isIgnored() throws Exception {
        when(budgetService.findBudgets(any(BudgetFilterDTO.class), eq(user), any()))
                .thenReturn(new org.springframework.data.domain.PageImpl<>(java.util.List.of(), org.springframework.data.domain.PageRequest.of(0, 10), 0));

        mockMvc.perform(get("/budget").param("userId", UUID.randomUUID().toString()))
                .andExpect(status().isOk());

        verify(budgetService).findBudgets(any(BudgetFilterDTO.class), eq(user), any());
    }
}
