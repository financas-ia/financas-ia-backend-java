package com.example.financas.pluggy.service;

import com.example.financas.category.repository.CategoryRepository;
import com.example.financas.pluggy.repository.*;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.*;

class PluggyUserLifecycleTest {

    @Test
    void onDeletionRequested_falhaDeUmItem_naoImpedeOsOutros() {
        ItemRepository items = mock(ItemRepository.class);
        PluggyItemService itemService = mock(PluggyItemService.class);
        UUID user = UUID.randomUUID();
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        when(items.findActiveIdsByUserId(user)).thenReturn(List.of(a, b));
        doThrow(new RuntimeException("falha")).when(itemService).disconnectOrMarkPending(a, user);

        new PluggyUserDeletionListener(items, itemService).onDeletionRequested(user);

        verify(itemService).disconnectOrMarkPending(a, user);
        verify(itemService).disconnectOrMarkPending(b, user);
    }

    @Test
    void erase_apagaNaOrdemDasFks() {
        TransactionsRepository tx = mock(TransactionsRepository.class);
        ForecastRepository forecast = mock(ForecastRepository.class);
        BudgetRepository budget = mock(BudgetRepository.class);
        AccountRepository account = mock(AccountRepository.class);
        ItemRepository item = mock(ItemRepository.class);
        CategoryRepository category = mock(CategoryRepository.class);
        UUID user = UUID.randomUUID();

        new PluggyUserDataEraser(tx, forecast, budget, account, item, category).erase(user);

        InOrder order = inOrder(tx, forecast, budget, account, item, category);
        order.verify(tx).deleteAllByUserId(user);
        order.verify(forecast).deleteAllByUserId(user);
        order.verify(budget).deleteAllByUserId(user);
        order.verify(account).deleteAllByUserId(user);
        order.verify(item).deleteAllByUserId(user);
        order.verify(category).deleteAllByOwnerId(user);
    }
}
