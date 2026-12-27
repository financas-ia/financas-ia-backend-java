package com.example.financas.investment.controller;

import com.example.financas.investment.domain.dto.PortfolioAnalysisDTO;
import com.example.financas.investment.service.PortfolioAnalysisService;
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
@RequestMapping("/investments/analysis")
@Tag(name = "Análise da carteira", description = "Retrato educativo da carteira, sem recomendação de investimento")
public class PortfolioAnalysisController {

    private final PortfolioAnalysisService analysisService;

    public PortfolioAnalysisController(PortfolioAnalysisService analysisService) {
        this.analysisService = analysisService;
    }

    @GetMapping
    @Operation(summary = "Analisa a própria carteira",
            description = "Concentração por classe, emissor e posição, vencimentos, tipo de rendimento da renda fixa, indicadores do "
                    + "Banco Central e observações com perguntas para refletir. Não usa IA e não diz o que fazer. Carteira vazia "
                    + "devolve total zero e listas vazias")
    @ApiResponse(responseCode = "200", description = "Análise retornada")
    @ApiResponse(responseCode = "401", description = "Usuário não autenticado")
    public ResponseEntity<PortfolioAnalysisDTO> analyze(@AuthenticationPrincipal User user) {
        return ResponseEntity.ok(analysisService.analyze(user.getId()));
    }
}
