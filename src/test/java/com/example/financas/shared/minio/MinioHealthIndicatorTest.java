package com.example.financas.shared.minio;

import io.minio.BucketExistsArgs;
import io.minio.MinioClient;
import org.junit.jupiter.api.Test;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.Status;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class MinioHealthIndicatorTest {

    private final MinioClient client = mock(MinioClient.class);

    @Test
    void health_bucketExistsOk_isUp() throws Exception {
        when(client.bucketExists(any(BucketExistsArgs.class))).thenReturn(true);

        assertEquals(Status.UP, new MinioHealthIndicator(client, Duration.ofSeconds(2)).health().getStatus());
    }

    @Test
    void health_bucketMissingButServiceReachable_isUp() throws Exception {
        when(client.bucketExists(any(BucketExistsArgs.class))).thenReturn(false);

        assertEquals(Status.UP, new MinioHealthIndicator(client, Duration.ofSeconds(2)).health().getStatus());
    }

    @Test
    void health_sdkThrows_isDownWithoutLeakingMessage() throws Exception {
        when(client.bucketExists(any(BucketExistsArgs.class)))
                .thenThrow(new IllegalStateException("http://minio:9000 accessKey=segredo"));

        Health health = new MinioHealthIndicator(client, Duration.ofSeconds(2)).health();

        assertEquals(Status.DOWN, health.getStatus());
        assertFalse(health.getDetails().toString().contains("segredo"));
        assertFalse(health.getDetails().toString().contains("minio:9000"));
    }

    @Test
    void health_timeout_isDown() throws Exception {
        when(client.bucketExists(any(BucketExistsArgs.class))).thenAnswer(inv -> {
            Thread.sleep(3000);
            return true;
        });

        assertEquals(Status.DOWN, new MinioHealthIndicator(client, Duration.ofMillis(100)).health().getStatus());
    }
}
