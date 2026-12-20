package com.example.financas.pluggy.config;

import ai.pluggy.client.PluggyClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

@Configuration
public class PluggyConfig {

    @Value("${pluggy.client-id}")
    private String clientId;

    @Value("${pluggy.client-secret}")
    private String clientSecret;

    @Value("${pluggy.http.connect-timeout-seconds:5}")
    private long connectTimeoutSeconds;

    @Value("${pluggy.http.read-timeout-seconds:15}")
    private long readTimeoutSeconds;

    @Value("${pluggy.http.call-timeout-seconds:30}")
    private long callTimeoutSeconds;

    @Bean
    public PluggyClient pluggyClient() {
        PluggyClient.PluggyClientBuilder builder = PluggyClient.builder()
                .clientIdAndSecret(clientId, clientSecret);
        builder.okHttpClientBuilder()
                .connectTimeout(Duration.ofSeconds(connectTimeoutSeconds))
                .readTimeout(Duration.ofSeconds(readTimeoutSeconds))
                .writeTimeout(Duration.ofSeconds(readTimeoutSeconds))
                .callTimeout(Duration.ofSeconds(callTimeoutSeconds));
        return builder.build();
    }
}
