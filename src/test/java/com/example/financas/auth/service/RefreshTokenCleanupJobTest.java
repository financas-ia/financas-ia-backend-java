package com.example.financas.auth.service;

import com.example.financas.config.db.DbContext;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RefreshTokenCleanupJobTest {

    @Test
    void run_deletesStaleRowsInsideSystemContextAndTransaction() {
        RefreshTokenService service = mock(RefreshTokenService.class);
        PlatformTransactionManager tm = mock(PlatformTransactionManager.class);
        when(tm.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        AtomicReference<DbContext.Resolved> seen = new AtomicReference<>();
        when(service.deleteStale()).thenAnswer(inv -> {
            seen.set(DbContext.resolve().orElse(null));
            return 4;
        });

        new RefreshTokenCleanupJob(service, tm).run();

        verify(service).deleteStale();
        verify(tm).commit(any());
        assertNotNull(seen.get());
        assertTrue(seen.get().system());
        assertEquals("job:refresh-token-cleanup", seen.get().reason());
    }

    @Test
    void run_whenDeleteFails_rollsBackAndPropagates() {
        RefreshTokenService service = mock(RefreshTokenService.class);
        PlatformTransactionManager tm = mock(PlatformTransactionManager.class);
        when(tm.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        when(service.deleteStale()).thenThrow(new IllegalStateException("db"));

        assertThrows(IllegalStateException.class, () -> new RefreshTokenCleanupJob(service, tm).run());

        verify(tm).rollback(any());
    }
}
