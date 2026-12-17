package com.example.financas.pluggy.controller;

import com.example.financas.pluggy.domain.dto.BudgetFilterDTO;
import com.example.financas.pluggy.domain.dto.BudgetResponseDTO;
import com.example.financas.pluggy.domain.dto.DefineBudgetDTO;
import com.example.financas.pluggy.domain.dto.TransactionalCategoryAmountDTO;
import com.example.financas.pluggy.service.BudgetService;
import com.example.financas.user.domain.entity.User;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/budget")
@Tag(name = "Endpoints para gerenciamento de orçamentos", description = "Endpoints que gerenciam os orçamentos mensais")
public class BudgetController {

    private final BudgetService budgetService;

    public BudgetController (BudgetService budgetService) {
        this.budgetService = budgetService;
    }

    @PostMapping()
    public ResponseEntity<BudgetResponseDTO> defineBudget(@RequestBody @Valid DefineBudgetDTO data, @AuthenticationPrincipal User user) {
        BudgetResponseDTO budget = this.budgetService.defineBudget(data, user);
        return ResponseEntity.ok().body(budget);
    }

    @GetMapping
    public ResponseEntity<Page<BudgetResponseDTO>> findBudgets(
            BudgetFilterDTO data,
            @PageableDefault(size = 10, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable,
            @AuthenticationPrincipal User user
    ) {
        Page<BudgetResponseDTO> budgets = this.budgetService.findBudgets(data, user, pageable);
        return ResponseEntity.ok().body(budgets);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Retorna um orçamento pelo id",
            description = "Retorna o orçamento somente se ele pertencer ao usuário autenticado. " +
                    "Orçamentos de outros usuários (inclusive para ADMIN) retornam 404")
    @ApiResponse(responseCode = "200", description = "Orçamento retornado com sucesso")
    @ApiResponse(responseCode = "401", description = "Usuário não autenticado")
    @ApiResponse(responseCode = "404", description = "Orçamento não encontrado para o usuário")
    public ResponseEntity<BudgetResponseDTO> findById(@PathVariable UUID id, @AuthenticationPrincipal User user) {
        BudgetResponseDTO budget = this.budgetService.findById(id, user);
        return ResponseEntity.ok().body(budget);
    }
}
