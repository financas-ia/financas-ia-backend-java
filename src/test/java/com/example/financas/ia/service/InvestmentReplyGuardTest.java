package com.example.financas.ia.service;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.MessageChatMemoryAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.memory.InMemoryChatMemoryRepository;
import org.springframework.ai.chat.memory.MessageWindowChatMemory;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class InvestmentReplyGuardTest {

    private static final String REPLACEMENT = "texto fixo deste pedido";

    private final Logger logger = (Logger) LoggerFactory.getLogger(InvestmentReplyGuard.class);
    private final ListAppender<ILoggingEvent> logs = new ListAppender<>();

    @BeforeEach
    void captureLogs() {
        logs.start();
        logger.addAppender(logs);
    }

    @AfterEach
    void releaseLogs() {
        logger.detachAppender(logs);
    }

    private ChatClientResponse advise(ChatClientResponse response) {
        ChatClientRequest request = new ChatClientRequest(new Prompt(new UserMessage("pergunta sigilosa")), Map.of());
        CallAdvisorChain chain = mock(CallAdvisorChain.class);
        when(chain.nextCall(request)).thenReturn(response);
        return new InvestmentReplyGuard(() -> REPLACEMENT).adviseCall(request, chain);
    }

    private static ChatClientResponse reply(String text) {
        return new ChatClientResponse(new ChatResponse(List.of(new Generation(new AssistantMessage(text)))), Map.of());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            HGLG11 rende bem | codigo fora do contexto
            Venda tudo | ordem
            Sua carteira está ótima | juizo de valor
            Considere diversificar a carteira | conselho
            """)
    void adviseCall_replacedReply_logsOnlyTheReason(String text, String reason) {
        ChatClientResponse result = advise(reply(text));

        assertThat(result.chatResponse().getResult().getOutput().getText()).isEqualTo(REPLACEMENT);
        assertThat(logs.list).extracting(ILoggingEvent::getFormattedMessage)
                .containsExactly("Resposta do agente de investimentos trocada: " + reason);
    }

    /** Montado como em producao: o guard roda por dentro do advisor de memoria. */
    @Test
    void adviseCall_softAdvice_originalIsNotStored() {
        ChatMemory memory = MessageWindowChatMemory.builder().chatMemoryRepository(new InMemoryChatMemoryRepository()).build();
        ChatModel model = prompt -> reply("Considere diversificar a carteira").chatResponse();
        ChatClient client = ChatClient.builder(model)
                .defaultAdvisors(MessageChatMemoryAdvisor.builder(memory).build(), new InvestmentReplyGuard(() -> REPLACEMENT)).build();

        String answer = client.prompt().user("o que faço?")
                .advisors(a -> a.param(ChatMemory.CONVERSATION_ID, "invest:teste")).call().content();

        assertThat(answer).isEqualTo(REPLACEMENT);
        assertThat(memory.get("invest:teste")).extracting(Message::getText)
                .containsExactly("o que faço?", REPLACEMENT);
    }

    @Test
    void adviseCall_conceptAboutDiversifying_isKept() {
        ChatClientResponse response = reply("Diversificar é importante porque reduz o efeito de um único emissor");

        assertThat(advise(response)).isSameAs(response);
    }

    @ParameterizedTest
    @NullAndEmptySource
    void adviseCall_replyWithoutText_isKept(String text) {
        ChatClientResponse response = reply(text);

        assertThat(advise(response)).isSameAs(response);
        assertThat(logs.list).isEmpty();
    }

    @Test
    void adviseCall_noChatResponse_isKept() {
        ChatClientResponse response = new ChatClientResponse(null, Map.of());

        assertThat(advise(response)).isSameAs(response);
    }
}
