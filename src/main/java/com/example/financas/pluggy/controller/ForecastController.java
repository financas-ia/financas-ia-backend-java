package com.example.financas.pluggy.controller;

import com.example.financas.pluggy.domain.dto.ForecastResponseDTO;
import com.example.financas.pluggy.service.forecast.ForecastService;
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
@RequestMapping("/forecast")
@Tag(name = "Previsão de gastos", description = "Previsão de gastos mensais do usuário autenticado")
public class ForecastController {

    private final ForecastService forecastService;

    public ForecastController(ForecastService forecastService) {
        this.forecastService = forecastService;
    }

    @GetMapping
    @Operation(summary = "Previsão de gastos do mês",
            description = "Retorna a previsão total e por categoria do usuário autenticado (somente o próprio, inclusive para ADMIN). "
                    + "Sem o parâmetro month (yyyy-MM), usa o mês atual. Gera sob demanda se ainda não existir; "
                    + "com histórico insuficiente, devolve total nulo e insufficientData=true")
    @ApiResponse(responseCode = "200", description = "Previsão retornada")
    @ApiResponse(responseCode = "400", description = "Mês inválido, anterior a 2000 ou mais de 12 meses no futuro")
    @ApiResponse(responseCode = "401", description = "Usuário não autenticado")
    public ResponseEntity<ForecastResponseDTO> getForecast(@RequestParam(required = false) String month,
                                                           @AuthenticationPrincipal User user) {
        return ResponseEntity.ok(this.forecastService.findForUser(user.getId(), month));
    }
}
