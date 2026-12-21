package com.example.financas.config;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.PropertiesLoaderUtils;

import java.io.IOException;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

class ProdProfileProxyConfigTest {

    @Test
    void prodProfile_behindReverseProxy_usesNativeForwardedHeaders() throws IOException {
        Properties prod = PropertiesLoaderUtils.loadProperties(new ClassPathResource("application-prod.properties"));

        assertThat(prod.getProperty("server.forward-headers-strategy")).isEqualTo("native");
    }

    @Test
    void baseProfile_withoutProxy_doesNotTrustForwardedHeaders() throws IOException {
        Properties base = PropertiesLoaderUtils.loadProperties(new ClassPathResource("application.properties"));

        assertThat(base.getProperty("server.forward-headers-strategy")).isNull();
    }
}
