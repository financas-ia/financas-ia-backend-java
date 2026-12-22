package com.example.financas.admin.controller;

import com.example.financas.admin.domain.dto.AdminStatsDTO;
import com.example.financas.admin.service.AdminStatsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/admin")
@Tag(name = "Administração", description = "Endpoints do painel administrativo")
public class AdminStatsController {

    private final AdminStatsService adminStatsService;

    public AdminStatsController(AdminStatsService adminStatsService) {
        this.adminStatsService = adminStatsService;
    }

    @GetMapping("/stats")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Estatísticas agregadas do painel admin",
            description = "Somente Admins. totalUsers: contas existentes. activeUsersLast30Days: contas com login, "
                    + "verificação 2FA ou refresh de token nos últimos 30 dias (o histórico começa no deploy desta "
                    + "funcionalidade). Contas em exclusão não entram. O volume financeiro movimentado não é informado: "
                    + "administradores não acessam dados financeiros, nem agregados.")
    @ApiResponse(responseCode = "200", description = "Estatísticas retornadas")
    @ApiResponse(responseCode = "401", description = "Não autenticado")
    @ApiResponse(responseCode = "403", description = "Usuário sem perfil ADMIN")
    public ResponseEntity<AdminStatsDTO> getStats() {
        return ResponseEntity.ok(this.adminStatsService.getStats());
    }
}
