package com.example.financas.pluggy.controller;

import com.example.financas.exceptions.NotFoundException;
import com.example.financas.exceptions.RestExceptionHandle;
import com.example.financas.pluggy.domain.dto.BudgetResponseDTO;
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

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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
}
