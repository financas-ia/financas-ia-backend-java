package com.example.financas.pluggy.controller;

import ai.pluggy.client.PluggyClient;
import ai.pluggy.client.request.CreateConnectTokenRequest;
import ai.pluggy.client.response.ConnectTokenResponse;
import ai.pluggy.client.response.WebhookEventPayload;
import com.example.financas.exceptions.ForbiddenException;
import com.example.financas.pluggy.domain.dto.SaveItemDTO;
import com.example.financas.pluggy.domain.entity.AccountEntity;
import com.example.financas.pluggy.service.PluggyService;
import com.example.financas.user.domain.entity.User;
import jakarta.validation.Valid;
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
    }

    @GetMapping("/connect-token")
    public ResponseEntity<?> getConnectToken(@AuthenticationPrincipal User user) {
        try {
            CreateConnectTokenRequest request = new CreateConnectTokenRequest(
                    webhookUrl + "?token=" + URLEncoder.encode(webhookSecret, StandardCharsets.UTF_8),
                    user.getId().toString());
            Call<ConnectTokenResponse> call = pluggyClient.service().createConnectToken(request);
            Response<ConnectTokenResponse> response = call.execute();
            if (response.isSuccessful() && response.body() != null) {
                return ResponseEntity.ok(response.body());
            } else {
                return ResponseEntity.status(response.code())
                        .body("Error generating token in Pluggy: " + response.message());
            }
        } catch (IOException e) {
            return ResponseEntity.status(500)
                    .body(e.getMessage());
        }
    }

    @PostMapping("/save-item")
    public ResponseEntity<?> saveItem(
            @RequestBody @Valid SaveItemDTO data,
            @AuthenticationPrincipal User user
            ) {
        try {
            pluggyService.startAccount(data, user);
            return ResponseEntity.ok().build();
        } catch (ForbiddenException e) {
            throw e;
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.status(500).body(e.getMessage());
        }
    }

    @PostMapping("/webhook")
    public ResponseEntity<?> update(
            @RequestParam(name = "token", required = false) String token,
            @RequestBody @Valid WebhookEventPayload payload) {
        if (!isValidWebhookToken(token)) {
            return ResponseEntity.status(401).build();
        }
        try{
            this.pluggyService.update(payload);
            return ResponseEntity.ok().build();
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.status(500).body(e.getMessage());
        }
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
