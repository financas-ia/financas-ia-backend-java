package com.example.financas.pluggy.controller;

import ai.pluggy.client.PluggyClient;
import ai.pluggy.client.request.CreateConnectTokenRequest;
import ai.pluggy.client.response.ConnectTokenResponse;
import ai.pluggy.client.response.WebhookEventPayload;
import com.example.financas.pluggy.domain.dto.SaveItemDTO;
import com.example.financas.pluggy.domain.entity.AccountEntity;
import com.example.financas.pluggy.service.PluggyCalls;
import com.example.financas.pluggy.service.PluggyService;
import com.example.financas.user.domain.entity.User;
import jakarta.validation.Valid;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;

@Slf4j
@RestController
@RequestMapping("/pluggy")
public class PluggyController {

    private final PluggyClient pluggyClient;
    private final PluggyService pluggyService;

    private final String webhookUrl;
    private final String webhookSecret;

    public PluggyController(PluggyClient pluggyClient, PluggyService pluggyService,
                            @Value("${pluggy.webhook.url}") String webhookUrl,
                            @Value("${pluggy.webhook.secret}") String webhookSecret) {
        this.pluggyClient = pluggyClient;
        this.pluggyService = pluggyService;
        this.webhookUrl = webhookUrl;
        this.webhookSecret = webhookSecret;
        if (webhookUrl == null || webhookUrl.isBlank()) {
            log.warn("PLUGGY_WEBHOOK_URL vazia: o webhook da Pluggy nao sera registrado nos connect tokens.");
        }
    }

    @GetMapping("/connect-token")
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
    public ResponseEntity<Void> saveItem(
            @RequestBody @Valid SaveItemDTO data,
            @AuthenticationPrincipal User user
            ) {
        pluggyService.startAccount(data, user);
        return ResponseEntity.ok().build();
    }

    @PostMapping("/webhook")
    public ResponseEntity<Void> update(
            @RequestParam(name = "token", required = false) String token,
            @RequestBody @Valid WebhookEventPayload payload) {
        if (!isValidWebhookToken(token)) {
            return ResponseEntity.status(401).build();
        }
        this.pluggyService.update(payload);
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
