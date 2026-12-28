package com.example.financas.investment.client;

import org.springframework.http.client.JdkClientHttpRequestFactory;

import java.net.http.HttpClient;
import java.time.Duration;

/** Timeouts curtos das fontes de mercado: a analise funciona sem elas. */
final class ExternalHttp {

    private ExternalHttp() {
    }

    static JdkClientHttpRequestFactory requestFactory() {
        return requestFactory(Duration.ofSeconds(5));
    }

    static JdkClientHttpRequestFactory requestFactory(Duration readTimeout) {
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build());
        factory.setReadTimeout(readTimeout);
        return factory;
    }
}
