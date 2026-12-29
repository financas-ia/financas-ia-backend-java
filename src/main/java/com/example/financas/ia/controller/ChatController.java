package com.example.financas.ia.controller;

import com.example.financas.ia.domain.dto.ChatRequestDTO;
import com.example.financas.ia.domain.dto.ChatResponseDTO;
import com.example.financas.ia.service.ChatService;
import com.example.financas.user.domain.entity.User;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/ia")
@Tag(name = "Assistente de IA", description = "Chat sobre as finanças pessoais do usuário autenticado")
public class ChatController {

    private final ChatService chatService;

    public ChatController(ChatService chatService) {
        this.chatService = chatService;
    }

    @PostMapping("/chat")
    @Operation(summary = "Conversa com o assistente financeiro",
            description = "Responde sobre as finanças pessoais do usuário autenticado usando um resumo anonimizado "
                    + "(valores agregados e nomes de categoria; nunca dados pessoais). A conversa é sempre a do "
                    + "usuário autenticado; um identificador de conversa enviado pelo cliente é ignorado. "
                    + "O assistente não executa ações nem responde sobre investimentos, que ficam em "
                    + "/ia/investments/chat. Quando a mensagem pede para organizar o que está em \"Outros\" e há "
                    + "transações disponíveis, a resposta traz action = {\"type\":\"REVIEW_UNCATEGORIZED\",\"count\":N}, "
                    + "para o aplicativo abrir a revisão; nos demais casos o campo não é enviado. O chat não altera "
                    + "nenhuma transação")
    @ApiResponse(responseCode = "200", description = "Resposta do assistente")
    @ApiResponse(responseCode = "400", description = "Mensagem vazia ou maior que o limite")
    @ApiResponse(responseCode = "401", description = "Usuário não autenticado")
    @ApiResponse(responseCode = "429", description = "Limite de mensagens excedido (cabeçalho Retry-After)")
    @ApiResponse(responseCode = "503", description = "Assistente indisponível no momento")
    public ResponseEntity<ChatResponseDTO> chat(@RequestBody @Valid ChatRequestDTO request,
                                                @AuthenticationPrincipal User user) {
        return ResponseEntity.ok(this.chatService.chat(request.message(), user));
    }

    @DeleteMapping("/chat")
    @Operation(summary = "Apaga o histórico do chat",
            description = "Apaga a memória de conversa do usuário autenticado. Idempotente: sem histórico, também responde 204")
    @ApiResponse(responseCode = "204", description = "Histórico apagado")
    @ApiResponse(responseCode = "401", description = "Usuário não autenticado")
    public ResponseEntity<Void> clearHistory(@AuthenticationPrincipal User user) {
        this.chatService.clearHistory(user);
        return ResponseEntity.noContent().build();
    }
}
