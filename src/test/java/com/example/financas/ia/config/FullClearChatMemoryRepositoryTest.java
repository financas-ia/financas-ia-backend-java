package com.example.financas.ia.config;

import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.ai.chat.memory.ChatMemoryRepository;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import redis.clients.jedis.RedisClient;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class FullClearChatMemoryRepositoryTest {

    private static final List<Message> REMAINING = List.of(new UserMessage("resto"));

    private final ChatMemoryRepository delegate = mock(ChatMemoryRepository.class);
    private final RedisClient redis = mock(RedisClient.class);
    private final FullClearChatMemoryRepository repository =
            new FullClearChatMemoryRepository(delegate, redis, "chat-memory:");

    @Test
    void deleteByConversationId_partialDeletes_repeatsUntilEmptyAndRemovesCounter() {
        when(delegate.findByConversationId("user:1")).thenReturn(REMAINING, REMAINING, List.of());

        repository.deleteByConversationId("user:1");

        verify(delegate, times(3)).deleteByConversationId("user:1");
        verify(redis).del("chat-memory:counter:user\\:1");
    }

    @Test
    void deleteByConversationId_neverEmpty_throws() {
        when(delegate.findByConversationId("user:1")).thenReturn(REMAINING);

        assertThatThrownBy(() -> repository.deleteByConversationId("user:1")).isInstanceOf(IllegalStateException.class);

        verify(delegate, times(FullClearChatMemoryRepository.MAX_ROUNDS)).deleteByConversationId("user:1");
    }

    @Test
    void saveAll_existingMessages_clearsAllBeforeSavingAndKeepsCounter() {
        when(delegate.findByConversationId("user:1")).thenReturn(REMAINING, List.of());

        repository.saveAll("user:1", REMAINING);

        InOrder order = inOrder(delegate);
        order.verify(delegate, times(2)).deleteByConversationId("user:1");
        order.verify(delegate).saveAll("user:1", REMAINING);
        verify(redis, never()).del(anyString());
    }
}
