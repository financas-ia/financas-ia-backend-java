package com.example.financas.ia.service;

import com.example.financas.ia.repository.IaRepository;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.memory.ChatMemory;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

class IaUserDataEraserTest {

    private final IaRepository iaRepository = mock(IaRepository.class);
    private final ChatMemory chatMemory = mock(ChatMemory.class);
    private final IaUserDataEraser eraser = new IaUserDataEraser(iaRepository, chatMemory);

    @Test
    void erase_withUser_deletesTableAndClearsMemoryOfAllAgentsOfThatUserOnly() {
        UUID userId = UUID.randomUUID();

        eraser.erase(userId);

        verify(iaRepository).deleteByUserId(userId);
        verify(chatMemory).clear("user:" + userId);
        verify(chatMemory).clear("invest:" + userId);
        verifyNoMoreInteractions(iaRepository, chatMemory);
    }

    @Test
    void erase_calledTwice_doesNotFail() {
        UUID userId = UUID.randomUUID();

        eraser.erase(userId);
        eraser.erase(userId);

        verify(iaRepository, times(2)).deleteByUserId(userId);
        verify(chatMemory, times(2)).clear("user:" + userId);
        verify(chatMemory, times(2)).clear("invest:" + userId);
    }

    @Test
    void erase_redisFailure_propagatesException() {
        UUID userId = UUID.randomUUID();
        doThrow(new IllegalStateException("redis fora")).when(chatMemory).clear("user:" + userId);

        assertThrows(IllegalStateException.class, () -> eraser.erase(userId));
    }
}
