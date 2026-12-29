package com.example.financas.ia.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.api.CallAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * O agente explica, mas nao recomenda. Resposta que mande comprar ou vender, que de conselho brando sobre a carteira ("considere
 * diversificar"), que elogie, critique ou compare como melhor ou pior, ou com codigo de ativo que nao esta no contexto nem nas
 * perguntas do usuario, e trocada por um texto montado em Java ({@link InvestmentReplacementText}). Um por pedido: o texto tem
 * numeros do usuario. O filtro usa padroes de texto: reduz o risco, mas nao o elimina. Roda por
 * dentro do advisor de memoria (que tem ordem menor), entao a original nao e gravada.
 */
class InvestmentReplyGuard implements CallAdvisor {

    private static final Logger log = LoggerFactory.getLogger(InvestmentReplyGuard.class);

    private final Supplier<String> replacement;

    InvestmentReplyGuard(Supplier<String> replacement) {
        this.replacement = replacement;
    }

    @Override
    public ChatClientResponse adviseCall(ChatClientRequest request, CallAdvisorChain chain) {
        ChatClientResponse response = chain.nextCall(request);
        ChatResponse chatResponse = response.chatResponse();
        if (chatResponse == null || chatResponse.getResult() == null || chatResponse.getResult().getOutput().getText() == null) {
            return response;
        }
        // Respostas antigas do assistente ficam de fora: um codigo nao se torna permitido por ja ter sido citado por ele.
        String allowedText = request.prompt().getInstructions().stream()
                .filter(m -> m.getMessageType() == MessageType.SYSTEM || m.getMessageType() == MessageType.USER)
                .map(m -> m.getText() == null ? "" : m.getText()).collect(Collectors.joining("\n"));
        String reply = chatResponse.getResult().getOutput().getText();
        Set<String> mentioned = InvestmentTextRules.tickers(reply);
        Optional<String> reason = InvestmentTextRules.tickers(allowedText).containsAll(mentioned)
                ? InvestmentTextRules.chatViolation(reply)
                : Optional.of("codigo fora do contexto");
        if (reason.isEmpty()) {
            return response;
        }
        // So o motivo: nem a resposta nem a pergunta entram no log.
        log.info("Resposta do agente de investimentos trocada: {}", reason.get());
        return response.mutate().chatResponse(ChatResponse.builder().from(chatResponse)
                .generations(List.of(new Generation(new AssistantMessage(this.replacement.get())))).build()).build();
    }

    @Override
    public String getName() {
        return "investment-reply-guard";
    }

    @Override
    public int getOrder() {
        return 0;
    }
}
