package com.example.financas.ia.controller;

import com.example.financas.ia.domain.dto.InsightResponseDTO;
import com.example.financas.ia.service.InsightService;
import com.example.financas.user.domain.entity.User;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/ia/insights")
@Tag(name = "Insights de IA", description = "Insights mensais de IA sobre as finanças do usuário autenticado")
public class InsightController {

    private final InsightService insightService;

    public InsightController(InsightService insightService) {
        this.insightService = insightService;
    }

    @GetMapping
    @Operation(summary = "Lista os insights do usuário",
            description = "Insights mensais do usuário autenticado, paginados, do mais recente para o mais antigo "
                    + "(tamanho máximo da página: 100)")
    @ApiResponse(responseCode = "200", description = "Página de insights")
    @ApiResponse(responseCode = "401", description = "Usuário não autenticado")
    public Page<InsightResponseDTO> list(
            @AuthenticationPrincipal User user,
            @PageableDefault(size = 12, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        return this.insightService.list(user.getId(), pageable);
    }

    @PostMapping
    @Operation(summary = "Gera o insight do mês anterior sob demanda",
            description = "Gera, com um resumo anonimizado, o insight do mês anterior fechado do usuário autenticado. "
                    + "Cada mês tem um único insight e há um limite de gerações sob demanda por mês")
    @ApiResponse(responseCode = "201", description = "Insight gerado")
    @ApiResponse(responseCode = "401", description = "Usuário não autenticado")
    @ApiResponse(responseCode = "409", description = "O mês já tem insight ou não há dados suficientes")
    @ApiResponse(responseCode = "429", description = "Limite de gerações sob demanda excedido (cabeçalho Retry-After)")
    @ApiResponse(responseCode = "503", description = "Assistente indisponível no momento")
    public ResponseEntity<InsightResponseDTO> generate(@AuthenticationPrincipal User user) {
        return ResponseEntity.status(HttpStatus.CREATED).body(this.insightService.generateOnDemand(user.getId()));
    }
}
