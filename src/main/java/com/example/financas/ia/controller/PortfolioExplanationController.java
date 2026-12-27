package com.example.financas.ia.controller;

import com.example.financas.ia.domain.dto.PortfolioExplanationDTO;
import com.example.financas.ia.service.PortfolioExplanationService;
import com.example.financas.user.domain.entity.User;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/ia/investments/analysis")
@Tag(name = "Explicação da carteira", description = "Explicação por IA da análise da carteira, sem recomendação de investimento")
public class PortfolioExplanationController {

    private final PortfolioExplanationService explanationService;

    public PortfolioExplanationController(PortfolioExplanationService explanationService) {
        this.explanationService = explanationService;
    }

    @PostMapping
    @Operation(summary = "Explica a análise da própria carteira",
            description = "Devolve a mesma análise de GET /investments/analysis e uma explicação em linguagem simples das "
                    + "observações, adaptada à experiência respondida no perfil. Texto que diga o que fazer é descartado")
    @ApiResponse(responseCode = "200", description = "Análise e explicações retornadas")
    @ApiResponse(responseCode = "401", description = "Usuário não autenticado")
    @ApiResponse(responseCode = "409", description = "Carteira vazia")
    @ApiResponse(responseCode = "429", description = "Limite diário excedido; ver o header Retry-After")
    @ApiResponse(responseCode = "503", description = "Assistente indisponível; a análise sem IA continua em GET /investments/analysis")
    public ResponseEntity<PortfolioExplanationDTO> explain(@AuthenticationPrincipal User user) {
        return ResponseEntity.ok(explanationService.explain(user.getId()));
    }
}
