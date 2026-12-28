package com.example.financas.investment.controller;

import com.example.financas.investment.domain.dto.PortfolioQuotesDTO;
import com.example.financas.investment.service.PortfolioQuoteService;
import com.example.financas.user.domain.entity.User;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/investments/quotes")
@Tag(name = "Cotações da carteira", description = "Cotação dos ativos da B3 que a pessoa já tem")
public class PortfolioQuoteController {

    private final PortfolioQuoteService quoteService;

    public PortfolioQuoteController(PortfolioQuoteService quoteService) {
        this.quoteService = quoteService;
    }

    @GetMapping
    @Operation(summary = "Cotações dos ativos da própria carteira",
            description = "Última cotação conhecida de ações, ETFs e FIIs da carteira, com data e fonte. incomplete=true indica que "
                    + "falta alguma cotação recente; a atualização começa em segundo plano, então basta consultar de novo depois")
    @ApiResponse(responseCode = "200", description = "Cotações retornadas")
    @ApiResponse(responseCode = "401", description = "Usuário não autenticado")
    public ResponseEntity<PortfolioQuotesDTO> quotes(@AuthenticationPrincipal User user) {
        return ResponseEntity.ok(quoteService.quotes(user.getId()));
    }
}
