package com.example.financas.pluggy.service;

import com.example.financas.config.db.DbContext;
import com.example.financas.pluggy.repository.ItemRepository;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class PluggyDisconnectRetryJobTest {

    @Test
    void run_umItemPorVezEmSystemContext_falhaNaoImpedeOsOutros() {
        ItemRepository items = mock(ItemRepository.class);
        PluggyItemService itemService = mock(PluggyItemService.class);
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        List<String> reasons = new ArrayList<>();
        when(items.findPendingDisconnectIds(eq(3), any(Pageable.class))).thenAnswer(inv -> {
            reasons.add(DbContext.resolve().map(DbContext.Resolved::reason).orElse(null));
            return List.of(a, b);
        });
        doAnswer(inv -> {
            reasons.add(DbContext.resolve().map(DbContext.Resolved::reason).orElse(null));
            throw new RuntimeException("falha");
        }).when(itemService).retryPendingDisconnect(a, 3);
        doAnswer(inv -> {
            reasons.add(DbContext.resolve().map(DbContext.Resolved::reason).orElse(null));
            return null;
        }).when(itemService).retryPendingDisconnect(b, 3);

        new PluggyDisconnectRetryJob(items, itemService, 3).run();

        verify(itemService).retryPendingDisconnect(a, 3);
        verify(itemService).retryPendingDisconnect(b, 3);
        assertEquals(List.of("job:pluggy-disconnect-retry", "job:pluggy-disconnect-retry", "job:pluggy-disconnect-retry"), reasons);
    }
}
