package com.example.financas.pluggy.service;

import com.example.financas.auth.service.AuthService;
import com.example.financas.pluggy.domain.dto.TransactionsFilterDTO;
import com.example.financas.pluggy.domain.dto.TransactionsResponseDTO;
import com.example.financas.pluggy.domain.entity.Transactions;
import com.example.financas.pluggy.repository.TransactionsRepository;
import com.example.financas.pluggy.repository.spec.TransactionSpec;
import com.example.financas.user.domain.entity.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.domain.Specification;

import java.util.Collections;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

class TransactionsServiceTest {

    @Mock
    private TransactionsRepository transactionsRepository;

    @Mock
    private AuthService authService;

    @InjectMocks
    private TransactionsService transactionsService;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
    }

    @Test
    void findAllTransactions_withValidFilter_shouldReturnTransactions() {
        // Arrange
        User user = new User();
        user.setId(UUID.randomUUID());

        TransactionsFilterDTO filter = new TransactionsFilterDTO(null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null);
        Transactions transaction = new Transactions();
        transaction.setId(UUID.randomUUID());

        TransactionsResponseDTO responseDTO = new TransactionsResponseDTO(transaction);
        Page<TransactionsResponseDTO> expectedPage = new PageImpl<>(List.of(responseDTO));

        when(authService.validateUserAndDefineUserId(any(), any(User.class))).thenReturn(user.getId());
        when(transactionsRepository.findAll(any(Specification.class), any(PageRequest.class)))
                .thenReturn(new PageImpl<>(List.of(transaction)));

        // Act
        Page<TransactionsResponseDTO> result = transactionsService.findAllTransactions(PageRequest.of(0, 10), filter, user);

        // Assert
        assertEquals(expectedPage.getContent().size(), result.getContent().size());
        assertEquals(expectedPage.getContent().get(0).id(), result.getContent().get(0).id());
    }
}