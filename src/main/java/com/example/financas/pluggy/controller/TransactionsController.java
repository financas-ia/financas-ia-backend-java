package com.example.financas.pluggy.controller;

import com.example.financas.pluggy.domain.dto.CreateTransactionDTO;
import com.example.financas.pluggy.domain.dto.TransactionDetailDTO;
import com.example.financas.pluggy.domain.dto.TransactionListFilterDTO;
import com.example.financas.pluggy.domain.dto.UpdateTransactionDTO;
import com.example.financas.pluggy.service.TransactionCrudService;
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
@RequestMapping("/transactions")
@Tag(name = "Lancamentos", description = "Lancamentos manuais e ajuste de categoria das transacoes importadas")
public class TransactionsController {

    private final TransactionCrudService transactionCrudService;

    public TransactionsController(TransactionCrudService transactionCrudService) {
        this.transactionCrudService = transactionCrudService;
    }

    @GetMapping
    @Operation(summary = "Lista os lancamentos do usuario (manuais e Pluggy)",
            description = "Filtros opcionais: startDate/endDate (yyyy-MM-dd, inclusivos, fuso America/Sao_Paulo), categoryId (repetivel), "
                    + "type, source, accountId, minAmount/maxAmount (sobre o valor absoluto, inclusivos) e search (trecho da descricao). "
                    + "Ordem padrao: data decrescente. Sempre filtra pelo usuario autenticado (inclusive ADMIN); um userId enviado e ignorado. "
                    + "countsAs diz em qual total o lancamento entra (EXPENSE, INCOME ou NONE); para somar, usar esse campo e nao type. "
                    + "Pagina limitada a 100 itens. Lista vazia retorna content vazio")
    @ApiResponse(responseCode = "200", description = "Pagina de lancamentos")
    @ApiResponse(responseCode = "400", description = "Filtro invalido (startDate > endDate, minAmount > maxAmount, valor negativo, enum ou data malformados)")
    @ApiResponse(responseCode = "401", description = "Usuario nao autenticado")
    @ApiResponse(responseCode = "404", description = "Categoria do filtro nao encontrada para o usuario")
    public ResponseEntity<Page<TransactionDetailDTO>> list(
            TransactionListFilterDTO filter,
            @PageableDefault(size = 20, sort = {"date", "id"}, direction = Sort.Direction.DESC) Pageable pageable,
            @AuthenticationPrincipal User user) {
        return ResponseEntity.ok(transactionCrudService.list(filter, pageable, user));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Consulta uma transacao",
            description = "Retorna a transacao (manual ou Pluggy) somente se for do usuario autenticado; de outro usuario, 404 (inclusive para ADMIN)")
    @ApiResponse(responseCode = "200", description = "Transacao retornada")
    @ApiResponse(responseCode = "401", description = "Usuario nao autenticado")
    @ApiResponse(responseCode = "404", description = "Transacao nao encontrada para o usuario")
    public ResponseEntity<TransactionDetailDTO> findById(@PathVariable UUID id, @AuthenticationPrincipal User user) {
        return ResponseEntity.ok(transactionCrudService.findById(id, user));
    }

    @PostMapping
    @Operation(summary = "Cria um lancamento manual",
            description = "amount positivo com ate 2 casas; type DEBIT grava valor negativo e CREDIT positivo. "
                    + "A data pode ser passada ou ate 1 ano a frente. A categoria deve ser padrao ou propria, ativa e compativel com o tipo")
    @ApiResponse(responseCode = "201", description = "Lancamento criado")
    @ApiResponse(responseCode = "400", description = "Dados invalidos (valor, data, categoria inativa ou incompativel)")
    @ApiResponse(responseCode = "401", description = "Usuario nao autenticado")
    @ApiResponse(responseCode = "404", description = "Categoria nao encontrada para o usuario")
    public ResponseEntity<TransactionDetailDTO> create(@RequestBody @Valid CreateTransactionDTO dto,
                                                       @AuthenticationPrincipal User user) {
        return ResponseEntity.status(HttpStatus.CREATED).body(transactionCrudService.create(dto, user));
    }

    @PatchMapping("/{id}")
    @Operation(summary = "Edita um lancamento",
            description = "Campos nulos nao mudam. Em transacao importada da Pluggy so a categoria pode ser trocada "
                    + "(marca categoryOverridden); outros campos retornam 400")
    @ApiResponse(responseCode = "200", description = "Transacao atualizada")
    @ApiResponse(responseCode = "400", description = "Dados invalidos ou campo nao editavel em transacao Pluggy")
    @ApiResponse(responseCode = "401", description = "Usuario nao autenticado")
    @ApiResponse(responseCode = "404", description = "Transacao ou categoria nao encontrada para o usuario")
    public ResponseEntity<TransactionDetailDTO> update(@PathVariable UUID id,
                                                       @RequestBody @Valid UpdateTransactionDTO dto,
                                                       @AuthenticationPrincipal User user) {
        return ResponseEntity.ok(transactionCrudService.update(id, dto, user));
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Exclui um lancamento manual",
            description = "Transacoes importadas da Pluggy nao podem ser excluidas (400)")
    @ApiResponse(responseCode = "204", description = "Lancamento excluido")
    @ApiResponse(responseCode = "400", description = "Transacao Pluggy nao pode ser excluida")
    @ApiResponse(responseCode = "401", description = "Usuario nao autenticado")
    @ApiResponse(responseCode = "404", description = "Transacao nao encontrada para o usuario")
    public ResponseEntity<Void> delete(@PathVariable UUID id, @AuthenticationPrincipal User user) {
        transactionCrudService.delete(id, user);
        return ResponseEntity.noContent().build();
    }
}
