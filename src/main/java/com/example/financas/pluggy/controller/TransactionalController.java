package com.example.financas.pluggy.controller;

import com.example.financas.pluggy.domain.dto.TransactionalCategoryAmountDTO;
import com.example.financas.pluggy.domain.dto.TransactionalCategoryAmountRequestDTO;
import com.example.financas.pluggy.domain.dto.TransactionsFilterDTO;
import com.example.financas.pluggy.domain.dto.TransactionsResponseDTO;
import com.example.financas.pluggy.service.TransactionsService;
import com.example.financas.user.domain.entity.User;
import jakarta.validation.Valid;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/transactional")
@Tag(name = "Endpoints para gerenciamento de transações", description = "Endpoints que gerenciam todas as transações")
public class TransactionalController {

    private final TransactionsService transactionsService;

    public TransactionalController(TransactionsService transactionsService) {
        this.transactionsService = transactionsService;
    }

    @GetMapping()
    @Operation(summary = "Retorna todas as transações do banco de dados",
            description = "Recebe um DTO de filtros e retorna todas as transações compativeis. " +
                    "Se o usuario for um admin ele pode acessar todas as transações ou passar o id de um user especifico, " +
                    "se o usuario não for um admin ele so pode acessar suas transações (não importa o id que ele passar no filtro)")
    @ApiResponse(responseCode = "200", description = "Transações retornadas com sucesso")
    @ApiResponse(responseCode = "403", description = "Usuario não possui autorização para acessar essa rota")
    public ResponseEntity<Page<TransactionsResponseDTO>> findAllTransactions(
            @PageableDefault(size = 10, sort = "date", direction = Sort.Direction.DESC) Pageable pageable,
            TransactionsFilterDTO transactionsFilter,
            @AuthenticationPrincipal User user
            ) {
        Page<TransactionsResponseDTO> transactions = this.transactionsService.findAllTransactions(pageable, transactionsFilter, user);
        return ResponseEntity.ok().body(transactions);
    }

    @GetMapping("/{id}")
    public ResponseEntity<TransactionsResponseDTO> findById(@PathVariable UUID transactionalId , @AuthenticationPrincipal User user) {
        TransactionsResponseDTO transaction = this.transactionsService.findTransactionById(transactionalId, user);
        return ResponseEntity.ok().body(transaction);
    }
    @GetMapping("/calculate")
    public ResponseEntity<List<TransactionalCategoryAmountDTO>> calculateSumAndAvg(
            @Valid TransactionalCategoryAmountRequestDTO data,
            @AuthenticationPrincipal User user
            ) {
        List<TransactionalCategoryAmountDTO> dataReturn = this.transactionsService.calculateAvgAndSUM(data, user);
        return ResponseEntity.ok().body(dataReturn);
    }
}
