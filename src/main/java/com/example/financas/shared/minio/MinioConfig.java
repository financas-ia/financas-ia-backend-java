package com.example.financas.shared.minio;

import io.minio.MinioClient;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;

@Configuration
@ConditionalOnProperty(name = "storage.provider", havingValue = "minio", matchIfMissing = true)
public class MinioConfig {

    @Value("${MINIO_URL}")
    private String url;

    @Value("${MINIO_ROOT_USER}")
    private String user;

    @Value("${MINIO_ROOT_PASSWORD}")
    private String password;

    // Vazia no MinIO local; no Cloudflare R2 use "auto".
    @Value("${minio.region:}")
    private String region;

    @Bean
    public MinioClient minioClient() {
        MinioClient.Builder builder = MinioClient.builder()
                .endpoint(url)
                .credentials(user, password);
        if (StringUtils.hasText(region)) {
            builder.region(region);
        }
        return builder.build();
    }
}
