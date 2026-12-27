package com.example.financas.pluggy.controller;

import ai.pluggy.client.PluggyClient;
import ai.pluggy.client.request.CreateConnectTokenRequest;
import ai.pluggy.client.response.ConnectTokenResponse;
import com.example.financas.pluggy.domain.dto.PluggyWebhookRequest;
import com.example.financas.pluggy.service.PluggyWebhookService;
import com.example.financas.pluggy.domain.dto.SaveItemDTO;
import com.example.financas.pluggy.domain.entity.AccountEntity;
import com.example.financas.pluggy.domain.dto.ItemResponseDTO;
import com.example.financas.pluggy.domain.dto.ReconnectItemResponseDTO;
import com.example.financas.pluggy.service.PluggyCalls;
import com.example.financas.pluggy.service.PluggyItemService;
import com.example.financas.pluggy.service.PluggyService;
import com.example.financas.user.domain.entity.User;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.UUID;

@Slf4j
@RestController
@Tag(name = "Pluggy", description = "Conexoes Open Finance (Pluggy)")
@RequestMapping("/pluggy")
public class PluggyController {

    private final PluggyClient pluggyClient;
    private final PluggyService pluggyService;
    private final PluggyItemService itemService;
    private final PluggyWebhookService webhookService;

    private final String webhookUrl;
    private final String webhookSecret;

    public PluggyController(PluggyClient pluggyClient, PluggyService pluggyService, PluggyItemService itemService,
                            PluggyWebhookService webhookService,
                            @Value("${pluggy.webhook.url}") String webhookUrl,
                            @Value("${pluggy.webhook.secret}") String webhookSecret) {
        this.pluggyClient = pluggyClient;
        this.pluggyService = pluggyService;
        this.itemService = itemService;
        this.webhookService = webhookService;
        this.webhookUrl = webhookUrl;
        this.webhookSecret = webhookSecret;
        if (webhookUrl == null || webhookUrl.isBlank()) {
            log.warn("PLUGGY_WEBHOOK_URL vazia: o webhook da Pluggy nao sera registrado nos connect tokens.");
        }
    }

    @GetMapping("/connect-token")
    @Operation(summary = "Gera o connect token da Pluggy para conectar um banco")
    @ApiResponse(responseCode = "200", description = "Connect token gerado")
    @ApiResponse(responseCode = "401", description = "Usuário não autenticado")
    @ApiResponse(responseCode = "502", description = "Pluggy indisponível")
    public ResponseEntity<ConnectTokenResponse> getConnectToken(@AuthenticationPrincipal User user) {
        String webhook = (webhookUrl == null || webhookUrl.isBlank())
                ? null
                : webhookUrl + "?token=" + URLEncoder.encode(webhookSecret, StandardCharsets.UTF_8);
        CreateConnectTokenRequest request = new CreateConnectTokenRequest(
                webhook,
                user.getId().toString());
        ConnectTokenResponse token = PluggyCalls.execute(
                pluggyClient.service().createConnectToken(request), "createConnectToken");
        return ResponseEntity.ok(token);
    }

    @PostMapping("/save-item")
    @Operation(summary = "Salva o item conectado na Pluggy e inicia a importação de contas e transações")
    @ApiResponse(responseCode = "200", description = "Item salvo e importação iniciada")
    @ApiResponse(responseCode = "400", description = "Dados de entrada inválidos")
    @ApiResponse(responseCode = "401", description = "Usuário não autenticado")
    public ResponseEntity<Void> saveItem(
            @RequestBody @Valid SaveItemDTO data,
            @AuthenticationPrincipal User user
            ) {
        pluggyService.startAccount(data, user);
        return ResponseEntity.ok().build();
    }

    @GetMapping("/items")
    @Operation(summary = "Lista as conexoes bancarias do usuario autenticado")
    @ApiResponse(responseCode = "200", description = "Pagina de itens, com status, instituicao e ultima sincronizacao")
    public ResponseEntity<Page<ItemResponseDTO>> listItems(
            @AuthenticationPrincipal User user,
            @PageableDefault(size = 20, sort = "institutionName") Pageable pageable) {
        return ResponseEntity.ok(itemService.list(user, pageable));
    }

    @DeleteMapping("/items/{id}")
    @Operation(summary = "Desconecta um item: remove na Pluggy e para de sincronizar, mantendo o historico")
    @ApiResponse(responseCode = "204", description = "Item desconectado")
    @ApiResponse(responseCode = "404", description = "Item inexistente ou de outro usuario")
    @ApiResponse(responseCode = "502", description = "Pluggy indisponivel; nada foi alterado")
    public ResponseEntity<Void> disconnectItem(@PathVariable UUID id, @AuthenticationPrincipal User user) {
        itemService.disconnect(id, user.getId());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/items/{id}/reconnect")
    @Operation(summary = "Gera o connect token de atualizacao do item",
            description = "Devolve o connect token (accessToken) e o identificador do item na Pluggy (pluggyItemId), "
                    + "que o widget recebe em updateItem para abrir no modo de atualizacao")
    @ApiResponse(responseCode = "200", description = "Connect token e identificador do item na Pluggy")
    @ApiResponse(responseCode = "404", description = "Item inexistente ou de outro usuario")
    @ApiResponse(responseCode = "409", description = "Item desconectado; faca uma conexao nova")
    public ResponseEntity<ReconnectItemResponseDTO> reconnectItem(@PathVariable UUID id, @AuthenticationPrincipal User user) {
        return ResponseEntity.ok(itemService.reconnectToken(id, user));
    }

    @PostMapping("/items/{id}/sync")
    @Operation(summary = "Sincroniza o item manualmente (limite de frequencia por item)")
    @ApiResponse(responseCode = "200", description = "Sincronizado")
    @ApiResponse(responseCode = "404", description = "Item inexistente ou de outro usuario")
    @ApiResponse(responseCode = "409", description = "Item desconectado")
    @ApiResponse(responseCode = "429", description = "Sincronizacao recente; veja o cabecalho Retry-After")
    public ResponseEntity<ItemResponseDTO> syncItem(@PathVariable UUID id, @AuthenticationPrincipal User user) {
        return ResponseEntity.ok(itemService.sync(id, user.getId()));
    }

    @PostMapping("/webhook")
    @Operation(summary = "Recebe os eventos do webhook da Pluggy (rota pública, autenticada por segredo)")
    @ApiResponse(responseCode = "200", description = "Evento recebido")
    @ApiResponse(responseCode = "400", description = "Payload inválido")
    @ApiResponse(responseCode = "401", description = "Segredo do webhook inválido")
    public ResponseEntity<Void> update(
            @RequestParam(name = "token", required = false) String token,
            @RequestBody @Valid PluggyWebhookRequest payload) {
        if (!isValidWebhookToken(token)) {
            return ResponseEntity.status(401).build();
        }
        this.webhookService.receive(payload);
        return ResponseEntity.ok().build();
    }

    // Sem segredo configurado, nenhum webhook é aceito.
    private boolean isValidWebhookToken(String token) {
        if (webhookSecret.isBlank() || token == null) {
            return false;
        }
        return MessageDigest.isEqual(
                webhookSecret.getBytes(StandardCharsets.UTF_8),
                token.getBytes(StandardCharsets.UTF_8));
    }
}
