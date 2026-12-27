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
import java.util.Set;
import java.util.stream.Collectors;

/**
 * No chat livre o agente nao recomenda ativo novo. Resposta com codigo que nao esta no contexto nem nas perguntas do usuario
 * e trocada por um texto fixo. Roda por dentro do advisor de memoria (que tem ordem menor), entao a original nao e gravada.
 */
class InvestmentReplyGuard implements CallAdvisor {

    static final String REPLACEMENT = "Não indico ativos específicos aqui no chat. Para receber sugestões de acordo com o seu "
            + "perfil e a sua carteira, use a opção \"Recomendar\". Posso explicar conceitos, comentar a sua carteira ou a sua "
            + "última recomendação.";

    private static final Logger log = LoggerFactory.getLogger(InvestmentReplyGuard.class);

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
        Set<String> mentioned = InvestmentTextRules.tickers(chatResponse.getResult().getOutput().getText());
        if (InvestmentTextRules.tickers(allowedText).containsAll(mentioned)) {
            return response;
        }
        log.info("Resposta do agente de investimentos trocada: citava ativo fora do contexto");
        return response.mutate().chatResponse(ChatResponse.builder().from(chatResponse)
                .generations(List.of(new Generation(new AssistantMessage(REPLACEMENT)))).build()).build();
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
