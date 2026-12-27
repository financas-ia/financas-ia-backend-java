package com.example.financas.report.controller;

import com.example.financas.report.domain.dto.ExpenseReportResponseDTO;
import com.example.financas.report.service.ExpenseReportService;
import com.example.financas.user.domain.entity.User;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/reports/expenses")
@Tag(name = "Relatório de gastos e ganhos", description = "Relatório mensal do usuário autenticado")
public class ExpenseReportController {

    private final ExpenseReportService expenseReportService;

    public ExpenseReportController(ExpenseReportService expenseReportService) {
        this.expenseReportService = expenseReportService;
    }

    @GetMapping
    @Operation(summary = "Resumo mensal de gastos e ganhos",
            description = "Retorna totais, saldo, orçamento e categorias de gasto e de ganho do usuário autenticado "
                    + "(somente o próprio, inclusive para ADMIN). Sem o parâmetro month (yyyy-MM), usa o mês atual, "
                    + "no fuso America/Sao_Paulo. O mês atual sai com status PARTIAL; meses passados, com CLOSED")
    @ApiResponse(responseCode = "200", description = "Resumo retornado; mês sem lançamentos vem com hasData=false")
    @ApiResponse(responseCode = "400", description = "Mês malformado, anterior a 2000-01 ou futuro")
    @ApiResponse(responseCode = "401", description = "Usuário não autenticado")
    public ResponseEntity<ExpenseReportResponseDTO> getMonthlyReport(@RequestParam(required = false) String month,
                                                                     @AuthenticationPrincipal User user) {
        return ResponseEntity.ok(this.expenseReportService.monthlyReport(month, user));
    }
}
