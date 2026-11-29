/*package com.example.financas.pluggy.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.financas.exceptions.ForbiddenException;
import com.example.financas.pluggy.domain.dto.TransactionsFilterDTO;
import com.example.financas.pluggy.domain.dto.TransactionsResponseDTO;
import com.example.financas.pluggy.service.TransactionsService;
import com.example.financas.user.domain.entity.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

public class TransactionalControllerTest {

    @Mock
    private TransactionsService transactionsService;

    @InjectMocks
    private TransactionalController transactionalController;

    private MockMvc mockMvc;

    @BeforeEach
    public void setup() {
        MockitoAnnotations.openMocks(this);
        mockMvc = MockMvcBuilders.standaloneSetup(transactionalController).build();
        this.mockMvc = MockMvcBuilders.standaloneSetup(transactionalController)
                .setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver()) // 👈 ADICIONE ESSA LINHA!
                .build();
    }

    @Test
    public void findAllTransactions_withValidFilter_shouldReturnTransactions() throws Exception {
        // Arrange
        TransactionsResponseDTO transactionResponse = new TransactionsResponseDTO(
                UUID.randomUUID(),
                "234",
                "Transaction Description",
                BigDecimal.valueOf(100.0),
                OffsetDateTime.parse("2023-10-01T00:00:00Z"),
                "category",
                "type"
        );

        PageRequest pageRequest = PageRequest.of(0, 10);
        Page<TransactionsResponseDTO> transactionPage = new PageImpl<>(List.of(transactionResponse), pageRequest, 1);

        when(transactionsService.findAllTransactions(any(Pageable.class), any(TransactionsFilterDTO.class), any(User.class)))
                .thenReturn(transactionPage);

        // Act & Assert
        mockMvc.perform(get("/transactional")
                        .param("page", "0")
                        .param("size", "10")
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].description").value("Transaction Description"))
                .andExpect(jsonPath("$.content[0].amount").value(100.0));
    }

    @Test
    public void findAllTransactions_withInvalidUser_shouldReturnForbidden() throws Exception {
        // Arrange
        when(transactionsService.findAllTransactions(any(Pageable.class), any(TransactionsFilterDTO.class), any(User.class)))
                .thenThrow(new ForbiddenException("Access denied"));

        // Act & Assert
        mockMvc.perform(get("/transactional")
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Access denied"));
    }
}*/