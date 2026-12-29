package com.example.financas.category.controller;

import com.example.financas.category.domain.dto.AuthorizeCategoryRuleDTO;
import com.example.financas.category.domain.dto.CategoryRuleResponseDTO;
import com.example.financas.category.service.CategoryRuleManagementService;
import com.example.financas.user.domain.entity.User;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/categories/rules")
@Tag(name = "Categorias", description = "Categorias padrão do sistema e categorias próprias do usuário")
public class CategoryRuleController {

    private final CategoryRuleManagementService ruleService;

    public CategoryRuleController(CategoryRuleManagementService ruleService) {
        this.ruleService = ruleService;
    }

    @PostMapping
    @Operation(summary = "Autoriza a categorização automática de uma descrição",
            description = "A descrição e o tipo (DEBIT/CREDIT) saem da transação informada. As próximas transações "
                    + "importadas iguais, que cairiam em \"Outros\", recebem a categoria; as já gravadas não mudam. "
                    + "Repetir não duplica; autorizar de novo, com a mesma categoria ou outra, limpa o conflito. "
                    + "Há uma regra por descrição: autorizar para o outro tipo substitui a anterior. "
                    + "Recusado para descrição genérica, transferência, intermediador de compra, pagamento de "
                    + "fatura, estorno e transferência entre contas próprias")
    @ApiResponse(responseCode = "200", description = "Regra automática gravada")
    @ApiResponse(responseCode = "400", description = "Categoria \"Outros\", inativa ou incompatível, ou transação que não pode ter regra")
    @ApiResponse(responseCode = "401", description = "Usuário não autenticado")
    @ApiResponse(responseCode = "404", description = "Transação ou categoria não encontrada para o usuário")
    public ResponseEntity<CategoryRuleResponseDTO> authorize(@RequestBody @Valid AuthorizeCategoryRuleDTO dto,
                                                             @AuthenticationPrincipal User user) {
        return ResponseEntity.ok(ruleService.authorize(dto, user));
    }

    @GetMapping
    @Operation(summary = "Lista as regras de categorização do usuário",
            description = "Sugestões aprendidas e regras automáticas, em ordem de descrição. auto=true traz só as "
                    + "automáticas e auto=false só as demais")
    @ApiResponse(responseCode = "200", description = "Página de regras")
    @ApiResponse(responseCode = "400", description = "Filtro inválido")
    @ApiResponse(responseCode = "401", description = "Usuário não autenticado")
    public ResponseEntity<Page<CategoryRuleResponseDTO>> list(@RequestParam(required = false) Boolean auto,
                                                              @PageableDefault(size = 20) Pageable pageable,
                                                              @AuthenticationPrincipal User user) {
        return ResponseEntity.ok(ruleService.list(auto, pageable, user));
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Remove uma regra de categorização",
            description = "Apaga a automação e a sugestão. Transações já categorizadas não mudam")
    @ApiResponse(responseCode = "204", description = "Regra removida")
    @ApiResponse(responseCode = "400", description = "Id inválido")
    @ApiResponse(responseCode = "401", description = "Usuário não autenticado")
    @ApiResponse(responseCode = "404", description = "Regra não encontrada para o usuário")
    public ResponseEntity<Void> delete(@PathVariable UUID id, @AuthenticationPrincipal User user) {
        ruleService.delete(id, user);
        return ResponseEntity.noContent().build();
    }
}
