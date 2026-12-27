package com.example.financas.pluggy.controller;

import com.example.financas.pluggy.domain.dto.AccountResponseDTO;
import com.example.financas.pluggy.service.AccountService;
import com.example.financas.user.domain.entity.User;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;


@RestController
@RequestMapping("/account")
@Tag(name = "Contas", description = "Endpoints para gerenciamento de contas em banco do usuario")
public class AccountController {

    private final AccountService accountService;

    public AccountController(AccountService accountService) {
        this.accountService = accountService;
    }

    @GetMapping
    @Operation(summary = "Lista as contas do usuario autenticado",
            description = "Retorna de forma paginada somente as contas em banco do usuario autenticado. " +
                    "Contas de outros usuarios (inclusive para ADMIN) nunca sao retornadas. " +
                    "Cada conta traz o nome e a imagem da instituicao (institutionName e institutionImageUrl). " +
                    "Contas inativas (removidas, desconectadas ou nao mais suportadas) tambem sao incluidas, " +
                    "com active igual a false. itemId e o id interno da conexao, usado em /pluggy/items/{id}. " +
                    "Ordenacao (sort) aceita id, name, type, subtype, number, balance, currencyCode, createdAt " +
                    "(ou created_at) e updatedAt (ou updated_at); o padrao e createdAt decrescente. " +
                    "Se nao houver contas, uma pagina vazia e retornada")
    @ApiResponse(responseCode = "200", description = "Contas retornadas com sucesso")
    @ApiResponse(responseCode = "400", description = "Campo de ordenacao invalido")
    @ApiResponse(responseCode = "401", description = "Usuario nao autenticado")
    public ResponseEntity<Page<AccountResponseDTO>> findMyAccounts(
            @PageableDefault(size = 10, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable,
            @AuthenticationPrincipal User user) {
        Page<AccountResponseDTO> accounts = this.accountService.findMyAccounts(user, pageable);
        return ResponseEntity.ok().body(accounts);
    }
}
