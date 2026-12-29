package com.example.financas.pluggy.controller;

import com.example.financas.pluggy.domain.dto.UncategorizedGroupsDTO;
import com.example.financas.pluggy.domain.dto.UncategorizedSuggestionsDTO;
import com.example.financas.pluggy.domain.dto.UncategorizedSuggestionsRequestDTO;
import com.example.financas.pluggy.service.UncategorizedReviewService;
import com.example.financas.user.domain.entity.User;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/transactions/uncategorized")
@Tag(name = "Lancamentos", description = "Lancamentos manuais e ajuste de categoria das transacoes importadas")
public class UncategorizedTransactionsController {

    private final UncategorizedReviewService reviewService;

    public UncategorizedTransactionsController(UncategorizedReviewService reviewService) {
        this.reviewService = reviewService;
    }

    @GetMapping("/groups")
    @Operation(summary = "Agrupa as transacoes em Outros para revisao",
            description = "Grupos por descricao normalizada e tipo (DEBIT ou CREDIT) das transacoes importadas em \"Outros\" "
                    + "sem escolha do usuario, do maior para o menor (no empate, o mais recente primeiro). Os lancamentos de um "
                    + "grupo vem de /transactions/{sampleTransactionId}/similar. suggestion so vem de regra ja aprendida; esta "
                    + "rota nao usa IA. caution: VAGUE, TRANSFER, MARKETPLACE ou CONFLICT. Parametros page e size (padrao 20, "
                    + "maximo 30; sort e ignorado). Sao analisadas as 5000 candidatas mais recentes; truncated indica corte")
    @ApiResponse(responseCode = "200", description = "Pagina de grupos")
    @ApiResponse(responseCode = "401", description = "Usuario nao autenticado")
    public ResponseEntity<UncategorizedGroupsDTO> groups(@PageableDefault(size = 20) Pageable pageable,
                                                         @AuthenticationPrincipal User user) {
        return ResponseEntity.ok(reviewService.groups(pageable, user));
    }

    @PostMapping("/suggestions")
    @Operation(summary = "Sugere categorias para os grupos em Outros",
            description = "Recebe de 1 a 30 sampleTransactionId. Ordem: regra aprendida (source=RULE), cache e IA (source=AI), "
                    + "com no maximo uma chamada a IA por tipo. Nada e gravado nas transacoes nem nas regras. A IA recebe so "
                    + "as descricoes sem dados pessoais detectaveis e os nomes das categorias. Grupo vago, amostra que deixou "
                    + "de estar em \"Outros\" e resposta \"Outros\" vem com suggestion nulo. Cada chamada a IA consome uma "
                    + "unidade da cota por hora (padrao 20). aiAvailable=false: a IA estava indisponivel, ou a cota acabou depois "
                    + "da primeira chamada deste pedido; as sugestoes de regra e cache sao mantidas")
    @ApiResponse(responseCode = "200", description = "Uma entrada por amostra")
    @ApiResponse(responseCode = "400", description = "Lista vazia, com nulo ou com mais de 30 ids")
    @ApiResponse(responseCode = "401", description = "Usuario nao autenticado")
    @ApiResponse(responseCode = "404", description = "Transacao nao encontrada para o usuario")
    @ApiResponse(responseCode = "429", description = "Cota de sugestoes por IA esgotada (cabecalho Retry-After)")
    public ResponseEntity<UncategorizedSuggestionsDTO> suggestions(
            @RequestBody @Valid UncategorizedSuggestionsRequestDTO dto,
            @AuthenticationPrincipal User user) {
        return ResponseEntity.ok(reviewService.suggest(dto.sampleTransactionIds(), user));
    }
}
