package com.example.financas.category.controller;

import com.example.financas.category.domain.dto.CategoryFilterDTO;
import com.example.financas.category.domain.dto.CategoryResponseDTO;
import com.example.financas.category.domain.dto.CreateCategoryDTO;
import com.example.financas.category.domain.dto.UpdateCategoryDTO;
import com.example.financas.category.service.CategoryService;
import com.example.financas.user.domain.entity.User;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/categories")
@Tag(name = "Categorias", description = "Categorias padrao do sistema e categorias proprias do usuario")
public class CategoryController {

    private final CategoryService categoryService;

    public CategoryController(CategoryService categoryService) {
        this.categoryService = categoryService;
    }

    @GetMapping
    @Operation(summary = "Lista categorias",
            description = "Retorna as categorias padrao e as do usuario autenticado, paginadas. Por padrao so as ativas "
                    + "(active=false lista as inativas). Filtrar por kind=INCOME ou EXPENSE inclui as categorias BOTH")
    @ApiResponse(responseCode = "200", description = "Categorias retornadas com sucesso")
    @ApiResponse(responseCode = "401", description = "Usuario nao autenticado")
    public ResponseEntity<Page<CategoryResponseDTO>> findAll(
            @PageableDefault(size = 20, sort = "name", direction = Sort.Direction.ASC) Pageable pageable,
            CategoryFilterDTO filter,
            @AuthenticationPrincipal User user) {
        return ResponseEntity.ok(categoryService.findAll(pageable, filter, user));
    }

    @PostMapping
    @Operation(summary = "Cria uma categoria do usuario",
            description = "O nome e unico entre as categorias ativas do usuario, sem diferenciar maiusculas de minusculas")
    @ApiResponse(responseCode = "201", description = "Categoria criada")
    @ApiResponse(responseCode = "400", description = "Dados invalidos (nome vazio ou longo, tipo ausente)")
    @ApiResponse(responseCode = "401", description = "Usuario nao autenticado")
    @ApiResponse(responseCode = "409", description = "Ja existe categoria ativa com esse nome")
    public ResponseEntity<CategoryResponseDTO> create(@RequestBody @Valid CreateCategoryDTO dto,
                                                      @AuthenticationPrincipal User user) {
        return ResponseEntity.status(HttpStatus.CREATED).body(categoryService.create(dto, user));
    }

    @PatchMapping("/{id}")
    @Operation(summary = "Altera nome, icone ou situacao de uma categoria propria",
            description = "Campos nulos nao mudam; active=false desativa e active=true reativa. O tipo nao muda")
    @ApiResponse(responseCode = "200", description = "Categoria atualizada")
    @ApiResponse(responseCode = "400", description = "Dados invalidos")
    @ApiResponse(responseCode = "401", description = "Usuario nao autenticado")
    @ApiResponse(responseCode = "403", description = "Categoria padrao nao pode ser alterada")
    @ApiResponse(responseCode = "404", description = "Categoria nao encontrada para o usuario")
    @ApiResponse(responseCode = "409", description = "Ja existe categoria ativa com esse nome")
    public ResponseEntity<CategoryResponseDTO> update(@PathVariable UUID id,
                                                      @RequestBody @Valid UpdateCategoryDTO dto,
                                                      @AuthenticationPrincipal User user) {
        return ResponseEntity.ok(categoryService.update(id, dto, user));
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Exclui uma categoria propria",
            description = "Sem lancamentos, apaga de fato. Em uso, apenas inativa (active=false) e preserva os lancamentos. "
                    + "Devolve a categoria no estado final")
    @ApiResponse(responseCode = "200", description = "Categoria excluida ou inativada")
    @ApiResponse(responseCode = "401", description = "Usuario nao autenticado")
    @ApiResponse(responseCode = "403", description = "Categoria padrao nao pode ser excluida")
    @ApiResponse(responseCode = "404", description = "Categoria nao encontrada para o usuario")
    public ResponseEntity<CategoryResponseDTO> delete(@PathVariable UUID id, @AuthenticationPrincipal User user) {
        return ResponseEntity.ok(categoryService.delete(id, user));
    }
}
