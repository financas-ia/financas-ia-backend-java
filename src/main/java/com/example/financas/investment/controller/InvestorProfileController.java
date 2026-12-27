package com.example.financas.investment.controller;

import com.example.financas.investment.domain.dto.InvestorAnswersDTO;
import com.example.financas.investment.domain.dto.InvestorProfileDTO;
import com.example.financas.investment.service.InvestorProfileService;
import com.example.financas.user.domain.entity.User;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/investments/profile")
@Tag(name = "Perfil de investidor", description = "Questionário e perfil de risco do usuário")
public class InvestorProfileController {

    private final InvestorProfileService profileService;

    public InvestorProfileController(InvestorProfileService profileService) {
        this.profileService = profileService;
    }

    @GetMapping
    @Operation(summary = "Consulta o perfil de investidor",
            description = "Perfil vigente do usuário autenticado. expired=true indica que passou de 12 meses e deve ser refeito")
    @ApiResponse(responseCode = "200", description = "Perfil retornado")
    @ApiResponse(responseCode = "401", description = "Usuário não autenticado")
    @ApiResponse(responseCode = "404", description = "Questionário ainda não respondido")
    public ResponseEntity<InvestorProfileDTO> get(@AuthenticationPrincipal User user) {
        return ResponseEntity.ok(profileService.get(user.getId()));
    }

    @PutMapping
    @Operation(summary = "Responde o questionário",
            description = "Calcula e grava o perfil, válido por 12 meses, no lugar do anterior. Sem reserva de emergência ou com "
                    + "prazo curto, o perfil fica limitado a conservador")
    @ApiResponse(responseCode = "200", description = "Perfil calculado")
    @ApiResponse(responseCode = "400", description = "Resposta ausente ou inválida")
    @ApiResponse(responseCode = "401", description = "Usuário não autenticado")
    public ResponseEntity<InvestorProfileDTO> save(@RequestBody @Valid InvestorAnswersDTO answers,
                                                   @AuthenticationPrincipal User user) {
        return ResponseEntity.ok(profileService.save(user.getId(), answers));
    }
}
