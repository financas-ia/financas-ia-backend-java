package com.example.financas.ia.config;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.memory.InMemoryChatMemoryRepository;
import org.springframework.ai.chat.memory.MessageWindowChatMemory;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** O que chega ao modelo, com o ChatClient e o advisor de memoria reais; so o Gemini e falso. */
class ChatHistoryPromptTest {

    private static final String CONVERSATION = "user:1";

    private ChatModel model;
    private ChatMemory memory;
    private ChatClient client;

    @BeforeEach
    void setup() {
        model = mock(ChatModel.class);
        when(model.getOptions()).thenReturn(ChatOptions.builder().build());
        memory = MessageWindowChatMemory.builder().chatMemoryRepository(new InMemoryChatMemoryRepository())
                .maxMessages(28).build();
        client = new ChatMemoryConfig().chatClient(ChatClient.builder(model), memory);
    }

    private String ask(String question) {
        return client.prompt().user(question)
                .advisors(a -> a.param(ChatMemory.CONVERSATION_ID, CONVERSATION)).call().content();
    }

    private void modelReplies(String text) {
        when(model.call(any(Prompt.class)))
                .thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage(text)))));
    }

    private List<String> lastPrompt() {
        ArgumentCaptor<Prompt> captor = ArgumentCaptor.forClass(Prompt.class);
        verify(model, atLeastOnce()).call(captor.capture());
        return captor.getValue().getInstructions().stream().map(Message::getText).toList();
    }

    @Test
    void chat_perguntaAnteriorFalhou_naoVaiJuntoComANova() {
        when(model.call(any(Prompt.class))).thenThrow(new IllegalStateException("timeout"));
        assertThatThrownBy(() -> ask("quanto gastei?")).isInstanceOf(IllegalStateException.class);
        modelReplies("Na alimentação.");

        ask("onde posso diminuir os gastos?");

        assertThat(lastPrompt()).containsExactly("onde posso diminuir os gastos?");
    }

    @Test
    void chat_respostaAnteriorVazia_naoLevaAPerguntaNemAResposta() {
        modelReplies("  ");
        ask("quanto gastei?");
        modelReplies("Na alimentação.");

        ask("onde posso diminuir os gastos?");

        assertThat(lastPrompt()).containsExactly("onde posso diminuir os gastos?");
    }

    @Test
    void chat_falhaNoMeioDaConversa_mantemSoOsTurnosRespondidos() {
        modelReplies("R$ 170,00.");
        ask("quanto gastei?");
        when(model.call(any(Prompt.class))).thenThrow(new IllegalStateException("timeout"));
        assertThatThrownBy(() -> ask("como organizar o mês?")).isInstanceOf(IllegalStateException.class);
        reset(model);
        when(model.getOptions()).thenReturn(ChatOptions.builder().build());
        modelReplies("Na alimentação.");

        ask("onde diminuir?");

        assertThat(lastPrompt()).containsExactly("quanto gastei?", "R$ 170,00.", "onde diminuir?");
    }

    @Test
    void chat_perguntaRespondida_continuaNoHistorico() {
        modelReplies("R$ 170,00.");
        ask("quanto gastei?");

        ask("e no mês passado?");

        assertThat(lastPrompt()).containsExactly("quanto gastei?", "R$ 170,00.", "e no mês passado?");
        assertThat(memory.get(CONVERSATION)).hasSize(4);
    }
}
