package com.example.financas.category.service;

import com.example.financas.category.repository.CategoryRuleRepository;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

class CategoryRuleUserDataEraserTest {

    private final CategoryRuleRepository repository = mock(CategoryRuleRepository.class);
    private final CategoryRuleUserDataEraser eraser = new CategoryRuleUserDataEraser(repository);

    @Test
    void erase_withUser_deletesOnlyThatUsersRules() {
        UUID userId = UUID.randomUUID();

        eraser.erase(userId);

        verify(repository).deleteAllByUserId(userId);
        verifyNoMoreInteractions(repository);
    }

    @Test
    void erase_calledTwice_doesNotFail() {
        UUID userId = UUID.randomUUID();

        eraser.erase(userId);
        eraser.erase(userId);

        verify(repository, times(2)).deleteAllByUserId(userId);
    }
}
