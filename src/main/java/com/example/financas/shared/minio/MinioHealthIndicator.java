package com.example.financas.shared.minio;

import io.minio.BucketExistsArgs;
import io.minio.MinioClient;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.health.autoconfigure.contributor.ConditionalOnEnabledHealthIndicator;
import org.springframework.boot.health.contributor.AbstractHealthIndicator;
import org.springframework.boot.health.contributor.Health;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Health do MinIO: confere se o servico responde ({@code bucketExists}) com timeout curto. Nao expoe URL, usuario,
 * senha nem a mensagem do SDK (que pode trazer o endpoint): so o tipo da excecao no log e status DOWN. A chamada de
 * rede roda numa thread virtual para o timeout nao depender do cliente compartilhado, e fora de qualquer transacao.
 * {@code management.health.minio.enabled=false} desliga o indicador em ambiente sem armazenamento de objetos.
 */
@Component("minio")
@ConditionalOnProperty(name = "storage.provider", havingValue = "minio", matchIfMissing = true)
@ConditionalOnEnabledHealthIndicator("minio")
public class MinioHealthIndicator extends AbstractHealthIndicator {

    private static final String BUCKET_NAME = "financas-archives";

    private final MinioClient minioClient;
    private final Duration timeout;

    public MinioHealthIndicator(MinioClient minioClient,
                                @Value("${financas.health.minio.timeout:PT2S}") Duration timeout) {
        super("MinIO health check falhou");
        this.minioClient = minioClient;
        this.timeout = timeout;
    }

    @Override
    protected void doHealthCheck(Health.Builder builder) {
        CompletableFuture<Boolean> check = CompletableFuture.supplyAsync(() -> {
            try {
                return minioClient.bucketExists(BucketExistsArgs.builder().bucket(BUCKET_NAME).build());
            } catch (Exception e) {
                throw new IllegalStateException(e.getClass().getSimpleName());
            }
        }, runnable -> Thread.ofVirtual().start(runnable));
        try {
            check.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
            builder.up();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            check.cancel(true);
            builder.down();
        } catch (Exception e) {
            check.cancel(true);
            builder.down();
        }
    }
}
