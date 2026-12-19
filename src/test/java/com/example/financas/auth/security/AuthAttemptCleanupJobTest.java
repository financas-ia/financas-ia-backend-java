package com.example.financas.auth.security;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthAttemptCleanupJobTest {

    @Mock
    private AuthAttemptService service;
    @InjectMocks
    private AuthAttemptCleanupJob job;

    @Test
    void run_callsDeleteExpiredOutsideTransaction() {
        when(service.deleteExpired()).thenReturn(4);

        job.run();

        verify(service).deleteExpired();
    }
}
