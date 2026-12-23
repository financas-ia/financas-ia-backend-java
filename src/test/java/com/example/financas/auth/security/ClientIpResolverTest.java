package com.example.financas.auth.security;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.assertj.core.api.Assertions.assertThat;

class ClientIpResolverTest {

    private static MockHttpServletRequest request(String header) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("172.68.0.1");
        if (header != null) {
            request.addHeader("CF-Connecting-IP", header);
        }
        return request;
    }

    @Test
    void resolve_semCabecalhoConfigurado_ignoraOCabecalho() {
        assertThat(new ClientIpResolver("").resolve(request("1.2.3.4"))).isEqualTo("172.68.0.1");
    }

    @Test
    void resolve_cabecalhoConfigurado_usaOIpInformado() {
        assertThat(new ClientIpResolver("CF-Connecting-IP").resolve(request("1.2.3.4"))).isEqualTo("1.2.3.4");
    }

    @Test
    void resolve_cabecalhoAusenteOuVazio_usaOIpDaConexao() {
        ClientIpResolver resolver = new ClientIpResolver("CF-Connecting-IP");

        assertThat(resolver.resolve(request(null))).isEqualTo("172.68.0.1");
        assertThat(resolver.resolve(request("  "))).isEqualTo("172.68.0.1");
    }
}
