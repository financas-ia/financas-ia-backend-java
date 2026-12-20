package com.example.financas.pluggy.controller;

import com.example.financas.pluggy.domain.dto.TransactionalCategoryAmountDTO;
import com.example.financas.pluggy.domain.dto.TransactionalCategoryAmountRequestDTO;
import com.example.financas.pluggy.domain.dto.TransactionsFilterDTO;
import com.example.financas.pluggy.domain.dto.TransactionsResponseDTO;
import com.example.financas.pluggy.service.TransactionsService;
import com.example.financas.user.domain.entity.User;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/transactional")
@Tag(name = "Endpoints para gerenciamento de transações", description = "Endpoints que gerenciam todas as transações")
public class TransactionalController {

    private final TransactionsService transactionsService;

    public TransactionalController(TransactionsService transactionsService) {
        this.transactionsService = transactionsService;
    }

    @GetMapping()
    @Deprecated
    @Operation(summary = "Retorna todas as transações do banco de dados",
            deprecated = true,
            description = "DEPRECADO: use GET /transactions (modelo unificado, faixa de valor absoluta). Filtros de valor (com sinal, ou seja, debito e negativo): minAmount e maxAmount definem a faixa (inclusiva); amount continua sendo valor exato. Combinado com so um dos dois, amount vale como o limite que faltar (ex.: amount=50 e minAmount=20 => faixa 20 a 50); min > max retorna 400. Recebe um DTO de filtros e retorna as transações compativeis do usuario autenticado. " +
                    "O filtro sempre usa o usuario autenticado (inclusive para ADMIN); " +
                    "transações de outros usuarios nunca sao retornadas e um userId enviado e ignorado")
    @ApiResponse(responseCode = "200", description = "Transações retornadas com sucesso")
    @ApiResponse(responseCode = "401", description = "Usuario não autenticado")
    public ResponseEntity<Page<TransactionsResponseDTO>> findAllTransactions(
            @PageableDefault(size = 10, sort = "date", direction = Sort.Direction.DESC) Pageable pageable,
            TransactionsFilterDTO transactionsFilter,
            @AuthenticationPrincipal User user
            ) {
        Page<TransactionsResponseDTO> transactions = this.transactionsService.findAllTransactions(pageable, transactionsFilter, user);
        return ResponseEntity.ok().body(transactions);
    }

    @Deprecated
    @GetMapping("/{id}")
    @Operation(summary = "Retorna uma transação pelo id", deprecated = true,
            description = "Legado: use GET /transactions/{id}. Retorna a transação somente se ela pertencer ao usuário autenticado. " +
                    "Transações de outros usuários (inclusive para ADMIN) retornam 404. " +
                    "O campo category traz o nome da Category (ex.: Supermercado), não mais o texto cru da Pluggy")
    @ApiResponse(responseCode = "200", description = "Transação retornada com sucesso")
    @ApiResponse(responseCode = "400", description = "Id inválido")
    @ApiResponse(responseCode = "401", description = "Usuário não autenticado")
    @ApiResponse(responseCode = "404", description = "Transação não encontrada para o usuário")
    public ResponseEntity<TransactionsResponseDTO> findById(@PathVariable("id") UUID id , @AuthenticationPrincipal User user) {
        TransactionsResponseDTO transaction = this.transactionsService.findTransactionById(id, user);
        return ResponseEntity.ok().body(transaction);
    }

    @GetMapping("/calculate")
    @Operation(summary = "Calcula soma e média mensal de gastos por categoria",
            deprecated = true,
            description = "Recebe categorias (nomes em category e/ou ids em categoryId) e um período obrigatório (startDate e endDate) " +
                    "e retorna, por categoria, a soma dos gastos (lançamentos manuais e Pluggy) e a média mensal (escala 2, arredondamento HALF_UP). " +
                    "Id de categoria inexistente ou de outro usuário retorna 404. Os nomes em category são os da Category (ex.: Supermercado), " +
                    "não mais o texto cru da Pluggy; nome sem correspondência é ignorado")
    @ApiResponse(responseCode = "200", description = "Cálculo realizado com sucesso")
    @ApiResponse(responseCode = "400", description = "Parâmetros inválidos (nenhuma categoria, datas ausentes ou invertidas)")
    @ApiResponse(responseCode = "401", description = "Usuário não autenticado")
    @ApiResponse(responseCode = "404", description = "Categoria não encontrada para o usuário")
    public ResponseEntity<List<TransactionalCategoryAmountDTO>> calculateSumAndAvg(
            @Valid TransactionalCategoryAmountRequestDTO data,
            @AuthenticationPrincipal User user
            ) {
        List<TransactionalCategoryAmountDTO> dataReturn = this.transactionsService.calculateAvgAndSUM(data, user);
        return ResponseEntity.ok().body(dataReturn);
    }
}
