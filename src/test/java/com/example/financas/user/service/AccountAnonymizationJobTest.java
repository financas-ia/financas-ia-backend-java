package com.example.financas.user.service;

import com.example.financas.config.db.DbContext;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AccountAnonymizationJobTest {

    @Test
    void run_callsServiceInsideSystemContextWithReason() {
        AccountAnonymizationService service = mock(AccountAnonymizationService.class);
        AtomicReference<DbContext.Resolved> seen = new AtomicReference<>();
        when(service.anonymizeDue()).thenAnswer(inv -> {
            seen.set(DbContext.resolve().orElse(null));
            return 2;
        });

        new AccountAnonymizationJob(service).run();

        verify(service).anonymizeDue();
        assertTrue(seen.get().system());
        assertEquals("job:account-anonymization", seen.get().reason());
    }
}
