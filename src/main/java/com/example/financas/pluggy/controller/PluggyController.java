package com.example.financas.pluggy.controller;

import ai.pluggy.client.PluggyClient;
import ai.pluggy.client.request.CreateConnectTokenRequest;
import ai.pluggy.client.response.ConnectTokenResponse;
import ai.pluggy.client.response.WebhookEventPayload;
import com.example.financas.shared.exception.ExternalServiceException;
import com.example.financas.pluggy.domain.dto.SaveItemDTO;
import com.example.financas.pluggy.domain.entity.AccountEntity;
import com.example.financas.pluggy.service.PluggyService;
import com.example.financas.user.domain.entity.User;
import jakarta.validation.Valid;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import retrofit2.Response;
import retrofit2.Call;

import java.io.IOException;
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
        Response<ConnectTokenResponse> response;
        try {
            Call<ConnectTokenResponse> call = pluggyClient.service().createConnectToken(request);
            response = call.execute();
        } catch (IOException e) {
            throw new ExternalServiceException("Error generating token in Pluggy", e);
        }
        if (!response.isSuccessful() || response.body() == null) {
            throw new ExternalServiceException("Error generating token in Pluggy");
        }
        return ResponseEntity.ok(response.body());
    }

    @PostMapping("/save-item")
    public ResponseEntity<Void> saveItem(
            @RequestBody @Valid SaveItemDTO data,
            @AuthenticationPrincipal User user
            ) throws IOException {
        pluggyService.startAccount(data, user);
        return ResponseEntity.ok().build();
    }

    @PostMapping("/webhook")
    public ResponseEntity<Void> update(
            @RequestParam(name = "token", required = false) String token,
            @RequestBody @Valid WebhookEventPayload payload) throws IOException {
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
