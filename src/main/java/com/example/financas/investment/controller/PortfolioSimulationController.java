package com.example.financas.investment.controller;

import com.example.financas.investment.domain.dto.SimulationDTO;
import com.example.financas.investment.domain.dto.SimulationRequestDTO;
import com.example.financas.investment.service.PortfolioSimulationService;
import com.example.financas.user.domain.entity.User;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/investments/simulation")
@Tag(name = "Simulador da carteira", description = "Distribuição por classe com percentuais escolhidos pela pessoa")
public class PortfolioSimulationController {

    private final PortfolioSimulationService simulationService;

    public PortfolioSimulationController(PortfolioSimulationService simulationService) {
        this.simulationService = simulationService;
    }

    @PostMapping
    @Operation(summary = "Simula outra distribuição da carteira",
            description = "Compara a carteira atual com os percentuais informados, que devem somar 100. Classe omitida vale zero. "
                    + "totalAmount é opcional e substitui o total da carteira. Nada é gravado e nenhum percentual é sugerido")
    @ApiResponse(responseCode = "200", description = "Simulação calculada")
    @ApiResponse(responseCode = "400", description = "Percentual inválido, soma diferente de 100, classe repetida ou carteira vazia sem totalAmount")
    @ApiResponse(responseCode = "401", description = "Usuário não autenticado")
    public ResponseEntity<SimulationDTO> simulate(@RequestBody @Valid SimulationRequestDTO request,
                                                  @AuthenticationPrincipal User user) {
        return ResponseEntity.ok(simulationService.simulate(user.getId(), request));
    }
}
