package com.example.financas.report.controller;

import com.example.financas.report.domain.dto.ExpenseReportClosingResponseDTO;
import com.example.financas.report.domain.dto.ExpenseReportClosingSummaryDTO;
import com.example.financas.report.service.ExpenseReportClosingService;
import com.example.financas.user.domain.entity.User;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/reports/expenses")
@Tag(name = "Relatório de gastos e ganhos", description = "Relatório mensal do usuário autenticado")
public class ExpenseReportClosingController {

    private final ExpenseReportClosingService closingService;

    public ExpenseReportClosingController(ExpenseReportClosingService closingService) {
        this.closingService = closingService;
    }

    @PostMapping("/{month}/closing")
    @Operation(summary = "Gera ou refaz o fechamento de um mês",
            description = "Salva os totais e as categorias de um mês encerrado (yyyy-MM) do usuário autenticado. "
                    + "Refazer substitui os valores salvos")
    @ApiResponse(responseCode = "201", description = "Fechamento criado")
    @ApiResponse(responseCode = "200", description = "Fechamento refeito")
    @ApiResponse(responseCode = "400", description = "Mês malformado, anterior a 2000-01, atual ou futuro")
    @ApiResponse(responseCode = "401", description = "Usuário não autenticado")
    @ApiResponse(responseCode = "409", description = "Mês sem lançamentos")
    public ResponseEntity<ExpenseReportClosingResponseDTO> generate(@PathVariable String month,
                                                                    @AuthenticationPrincipal User user) {
        ExpenseReportClosingService.ClosingResult result = this.closingService.generate(month, user);
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK).body(result.closing());
    }

    @GetMapping("/closings")
    @Operation(summary = "Lista os fechamentos salvos",
            description = "Histórico do usuário autenticado, sempre do mês mais recente para o mais antigo")
    @ApiResponse(responseCode = "200", description = "Página de fechamentos")
    @ApiResponse(responseCode = "401", description = "Usuário não autenticado")
    public ResponseEntity<Page<ExpenseReportClosingSummaryDTO>> list(@AuthenticationPrincipal User user,
                                                                     @PageableDefault(size = 12) Pageable pageable) {
        return ResponseEntity.ok(this.closingService.list(user, pageable));
    }

    @GetMapping("/{month}/closing")
    @Operation(summary = "Consulta o fechamento de um mês",
            description = "Devolve os valores salvos. Quando o cálculo atual do mês é diferente, vem com "
                    + "outdated=true e os totais atuais em currentTotals")
    @ApiResponse(responseCode = "200", description = "Fechamento retornado")
    @ApiResponse(responseCode = "400", description = "Mês malformado, anterior a 2000-01 ou futuro")
    @ApiResponse(responseCode = "401", description = "Usuário não autenticado")
    @ApiResponse(responseCode = "404", description = "Não há fechamento salvo do usuário para o mês")
    public ResponseEntity<ExpenseReportClosingResponseDTO> find(@PathVariable String month,
                                                                @AuthenticationPrincipal User user) {
        return ResponseEntity.ok(this.closingService.find(month, user));
    }
}
