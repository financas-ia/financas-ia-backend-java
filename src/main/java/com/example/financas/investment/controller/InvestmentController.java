package com.example.financas.investment.controller;

import com.example.financas.investment.domain.dto.InvestmentPositionDTO;
import com.example.financas.investment.domain.dto.InvestmentSummaryDTO;
import com.example.financas.investment.service.InvestmentService;
import com.example.financas.user.domain.entity.User;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/investments")
@Tag(name = "Investimentos", description = "Carteira de investimentos importada da Pluggy")
public class InvestmentController {

    private final InvestmentService investmentService;

    public InvestmentController(InvestmentService investmentService) {
        this.investmentService = investmentService;
    }

    @GetMapping
    @Operation(summary = "Lista as posições da carteira",
            description = "Posições ativas do usuário autenticado (somente as próprias, inclusive para ADMIN), da maior para a "
                    + "menor. Campo nulo, como amountProfit, significa que a instituição não informou o valor")
    @ApiResponse(responseCode = "200", description = "Posições retornadas")
    @ApiResponse(responseCode = "401", description = "Usuário não autenticado")
    public ResponseEntity<Page<InvestmentPositionDTO>> list(@PageableDefault(size = 20) Pageable pageable,
                                                            @AuthenticationPrincipal User user) {
        return ResponseEntity.ok(investmentService.list(user.getId(), pageable));
    }

    @GetMapping("/summary")
    @Operation(summary = "Resumo da carteira",
            description = "Total, percentual por tipo de investimento e data da última sincronização. Carteira vazia devolve "
                    + "total zero e lista vazia")
    @ApiResponse(responseCode = "200", description = "Resumo retornado")
    @ApiResponse(responseCode = "401", description = "Usuário não autenticado")
    public ResponseEntity<InvestmentSummaryDTO> summary(@AuthenticationPrincipal User user) {
        return ResponseEntity.ok(investmentService.summary(user.getId()));
    }
}
