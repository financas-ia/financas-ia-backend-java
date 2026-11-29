/* package com.example.financas.pluggy.controller;

import com.example.financas.pluggy.domain.dto.DefineBudgetDTO;
import com.example.financas.pluggy.domain.entity.Budget;
import com.example.financas.pluggy.service.BudgetService;
import com.example.financas.user.domain.entity.User;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.MediaType;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.UUID;

import static org.springframework.test.web.servlet.MockMvcExtensionsKt.post;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.mockito.ArgumentMatchers.eq;

public class BudgetControllerTest {

    private final MockMvc mockMvc;

    private final ObjectMapper objectMapper;

    public BudgetControllerTest (MockMvc mockMvc, ObjectMapper objectMapper) {
        this.mockMvc = mockMvc;
        this.objectMapper = objectMapper;
    }

    @Mock
    private BudgetService budgetService;

    @InjectMocks
    private BudgetController budgetController;

    @Test
    void defineBudgetSucefully() throws Exception {
        UUID budgetId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        User user = new User();
        user.setId(userId);
        DefineBudgetDTO defineBudgetDTO = new DefineBudgetDTO(budgetId, new BigDecimal("1000.00"));
        String jsonDeEntrada = objectMapper.writeValueAsString(defineBudgetDTO);

        Budget budget = new Budget();
        budget.setMonthBudget(new BigDecimal("1000.00"));
        budget.setId(budgetId);

        when(budgetService.defineBudget(eq(defineBudgetDTO), eq(user))).thenReturn(budget);

        mockMvc.perform(post("/budget"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(jsonDeEntrada)
                .andExpect(status().isOk());
    }
}

*/
