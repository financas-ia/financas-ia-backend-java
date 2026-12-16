package com.example.financas.pluggy.controller;

import com.example.financas.exceptions.RestExceptionHandle;
import com.example.financas.pluggy.service.TransactionsService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class TransactionalCalculateControllerTest {

    @Mock
    private TransactionsService transactionsService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(new TransactionalController(transactionsService))
                .setControllerAdvice(new RestExceptionHandle())
                .build();
    }

    @Test
    void calculate_withoutStartDate_returnsBadRequest() throws Exception {
        mockMvc.perform(get("/transactional/calculate")
                        .param("category", "Food")
                        .param("endDate", "2026-03-10T00:00:00Z"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(transactionsService);
    }

    @Test
    void calculate_withoutCategory_returnsBadRequest() throws Exception {
        mockMvc.perform(get("/transactional/calculate")
                        .param("startDate", "2026-01-15T00:00:00Z")
                        .param("endDate", "2026-03-10T00:00:00Z"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(transactionsService);
    }
}
