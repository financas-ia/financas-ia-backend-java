package com.example.financas.ia.controller;

import com.example.financas.ia.domain.dto.ChatRequestDTO;
import com.example.financas.ia.domain.dto.InvestmentChatResponseDTO;
import com.example.financas.ia.service.InvestmentChatService;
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
@RequestMapping("/ia/investments")
@Tag(name = "Agente de Investimentos", description = "Chat sobre investimentos, separado do assistente de contas")
public class InvestmentChatController {

    private final InvestmentChatService chatService;

    public InvestmentChatController(InvestmentChatService chatService) {
        this.chatService = chatService;
    }

    @PostMapping("/chat")
    @Operation(summary = "Conversa com o agente de investimentos",
            description = "Explica conceitos, analisa a carteira importada e informa preço, variação e histórico de ativos "
                    + "citados e indicadores econômicos gravados, com data e fonte. Não acessa contas, transações nem "
                    + "orçamento, e não recomenda ativos: resposta que recomende é trocada por um texto com preço e "
                    + "variação dos ativos citados na pergunta (quando houver) e números da própria carteira. A conversa é sempre a do usuário autenticado e é separada da conversa de /ia/chat; um "
                    + "identificador de conversa enviado pelo cliente é ignorado. O campo assets traz os dados dos ativos "
                    + "do catálogo citados na pergunta atual (preço em BRL, variações em percentual e resumo do histórico), "
                    + "mesmo quando o texto é trocado; os pontos do gráfico vêm de "
                    + "GET /investments/market/assets/{code}/history")
    @ApiResponse(responseCode = "200", description = "Resposta do agente; assets só quando há ativo a mostrar")
    @ApiResponse(responseCode = "400", description = "Mensagem vazia ou maior que o limite")
    @ApiResponse(responseCode = "401", description = "Usuário não autenticado")
    @ApiResponse(responseCode = "429", description = "Limite de mensagens excedido (cabeçalho Retry-After)")
    @ApiResponse(responseCode = "503", description = "Agente indisponível no momento")
    public ResponseEntity<InvestmentChatResponseDTO> chat(@RequestBody @Valid ChatRequestDTO request,
                                                          @AuthenticationPrincipal User user) {
        return ResponseEntity.ok(this.chatService.chat(request.message(), user));
    }

    @DeleteMapping("/chat")
    @Operation(summary = "Apaga o histórico do agente de investimentos",
            description = "Apaga só a memória deste agente; a do assistente de contas não muda. Idempotente: sem "
                    + "histórico, também responde 204")
    @ApiResponse(responseCode = "204", description = "Histórico apagado")
    @ApiResponse(responseCode = "401", description = "Usuário não autenticado")
    public ResponseEntity<Void> clearHistory(@AuthenticationPrincipal User user) {
        this.chatService.clearHistory(user);
        return ResponseEntity.noContent().build();
    }
}
