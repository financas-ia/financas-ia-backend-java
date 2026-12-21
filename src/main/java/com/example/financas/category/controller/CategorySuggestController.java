package com.example.financas.category.controller;

import com.example.financas.category.domain.dto.CategorySuggestionDTO;
import com.example.financas.category.domain.dto.SuggestCategoryRequestDTO;
import com.example.financas.category.domain.dto.SuggestCategoryResponseDTO;
import com.example.financas.category.service.CategorizationService;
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
@RequestMapping("/categories")
@Tag(name = "Categorias", description = "Categorias padrão do sistema e categorias próprias do usuário")
public class CategorySuggestController {

    private final CategorizationService categorizationService;

    public CategorySuggestController(CategorizationService categorizationService) {
        this.categorizationService = categorizationService;
    }

    @PostMapping("/suggest")
    @Operation(summary = "Sugere a categoria de um lançamento",
            description = "Devolve uma sugestão, nunca a aplica nem grava nada. Usa primeiro a regra aprendida das "
                    + "escolhas do usuário (source=RULE) e, sem regra, a IA (source=AI), restrita às categorias ativas "
                    + "do usuário e padrão compatíveis com o tipo (DEBIT/CREDIT, opcional). À IA vão apenas a descrição "
                    + "sem dados pessoais detectáveis e os nomes das categorias, nunca valor, data ou identificadores. "
                    + "O valor (amount) é opcional e não é usado. Sem sugestão, ou com a IA indisponível, "
                    + "suggestion vem nulo e o usuário categoriza manualmente")
    @ApiResponse(responseCode = "200", description = "Sugestão retornada (suggestion nulo quando não houver)")
    @ApiResponse(responseCode = "400", description = "Descrição vazia ou maior que 200 caracteres")
    @ApiResponse(responseCode = "401", description = "Usuário não autenticado")
    @ApiResponse(responseCode = "429", description = "Limite de sugestões por IA excedido (cabeçalho Retry-After)")
    public ResponseEntity<SuggestCategoryResponseDTO> suggest(@RequestBody @Valid SuggestCategoryRequestDTO request,
                                                              @AuthenticationPrincipal User user) {
        CategorySuggestionDTO suggestion = categorizationService
                .suggest(user.getId(), request.description(), request.type())
                .map(CategorySuggestionDTO::new)
                .orElse(null);
        return ResponseEntity.ok(new SuggestCategoryResponseDTO(suggestion));
    }
}
