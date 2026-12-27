package com.example.financas.ia.controller;

import com.example.financas.ia.service.InvestmentRecommendationService;
import com.example.financas.investment.domain.dto.RecommendationDTO;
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
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/ia/investments/recommendations")
@Tag(name = "Recomendações de investimento", description = "Recomendação pelo perfil e pela carteira, com registro. Projeto de testes")
public class InvestmentRecommendationController {

    private final InvestmentRecommendationService recommendationService;

    public InvestmentRecommendationController(InvestmentRecommendationService recommendationService) {
        this.recommendationService = recommendationService;
    }

    @PostMapping
    @Operation(summary = "Gera uma recomendação",
            description = "O backend compara a carteira com a faixa do perfil e indica as classes abaixo dela e até cinco ativos de "
                    + "uma lista fixa, com cotação, data e fonte. O modelo escreve só o motivo e os riscos. Sem cotação recente, "
                    + "vêm só as classes e assetsStatus=QUOTES_UNAVAILABLE. balanced=true quando nenhuma classe foi indicada. Toda resposta é registrada")
    @ApiResponse(responseCode = "201", description = "Recomendação gerada e registrada")
    @ApiResponse(responseCode = "401", description = "Usuário não autenticado")
    @ApiResponse(responseCode = "409", description = "Questionário de perfil não respondido ou vencido")
    @ApiResponse(responseCode = "429", description = "Limite diário excedido; ver o header Retry-After")
    @ApiResponse(responseCode = "503", description = "Recomendação desligada neste ambiente ou assistente indisponível")
    public ResponseEntity<RecommendationDTO> recommend(@AuthenticationPrincipal User user) {
        return ResponseEntity.status(HttpStatus.CREATED).body(recommendationService.recommend(user.getId()));
    }

    @GetMapping
    @Operation(summary = "Lista as recomendações recebidas",
            description = "Somente as do usuário autenticado, da mais recente para a mais antiga")
    @ApiResponse(responseCode = "200", description = "Recomendações retornadas")
    @ApiResponse(responseCode = "401", description = "Usuário não autenticado")
    public ResponseEntity<Page<RecommendationDTO>> list(@PageableDefault(size = 10) Pageable pageable,
                                                        @AuthenticationPrincipal User user) {
        return ResponseEntity.ok(recommendationService.list(user.getId(), pageable));
    }
}
