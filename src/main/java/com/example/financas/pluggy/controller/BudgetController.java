package com.example.financas.pluggy.controller;

import com.example.financas.pluggy.domain.dto.BudgetFilterDTO;
import com.example.financas.pluggy.domain.dto.BudgetResponseDTO;
import com.example.financas.pluggy.domain.dto.DefineBudgetDTO;
import com.example.financas.pluggy.domain.dto.TransactionalCategoryAmountDTO;
import com.example.financas.pluggy.service.BudgetService;
import com.example.financas.user.domain.entity.User;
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
    public ResponseEntity<BudgetResponseDTO> findById(@PathVariable UUID id, @AuthenticationPrincipal User user) {
        BudgetResponseDTO budget = this.budgetService.findById(id, user);
        return ResponseEntity.ok().body(budget);
    }
}
