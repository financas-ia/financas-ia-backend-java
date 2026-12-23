package com.example.financas.shared.storage;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.io.ByteArrayInputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.headerDoesNotExist;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class SupabaseStorageClientTest {

    private static final String BASE = "https://proj.supabase.co/storage/v1";

    private final RestClient.Builder builder = RestClient.builder();
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

    private SupabaseStorageClient client(String key) {
        return new SupabaseStorageClient(builder, "https://proj.supabase.co/", key);
    }

    @Test
    void upload_chaveNova_mandaSoApikeyEDevolveUrlPublica() throws Exception {
        server.expect(requestTo(BASE + "/object/financas-archives/profile-pictures/user_1/a.png"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("apikey", "sb_secret_abc"))
                .andExpect(headerDoesNotExist("Authorization"))
                .andExpect(content().contentType(MediaType.IMAGE_PNG))
                .andExpect(content().bytes(new byte[]{1, 2, 3}))
                .andRespond(withSuccess());

        String url = client("sb_secret_abc").upload("profile-pictures/user_1/a.png",
                new ByteArrayInputStream(new byte[]{1, 2, 3}), 3, "image/png");

        assertThat(url).isEqualTo(BASE + "/object/public/financas-archives/profile-pictures/user_1/a.png");
        server.verify();
    }

    @Test
    void upload_chaveAntigaJwt_mandaTambemBearer_eErroDoSupabasePropaga() {
        server.expect(requestTo(BASE + "/object/financas-archives/x.png"))
                .andExpect(header("Authorization", "Bearer eyJ.a.b"))
                .andRespond(withStatus(org.springframework.http.HttpStatus.FORBIDDEN));

        assertThatThrownBy(() -> client("eyJ.a.b").upload("x.png", new ByteArrayInputStream(new byte[]{1}), 1, "image/png"))
                .isInstanceOf(RestClientResponseException.class);
    }

    @Test
    void deleteAll_listaApagaERepeteAteEsvaziar() {
        server.expect(requestTo(BASE + "/object/list/financas-archives"))
                .andExpect(content().json("{\"prefix\":\"profile-pictures/user_1\",\"offset\":0}"))
                .andRespond(withSuccess("[{\"name\":\"a.png\",\"id\":\"1\"}]", MediaType.APPLICATION_JSON));
        server.expect(requestTo(BASE + "/object/financas-archives"))
                .andExpect(method(HttpMethod.DELETE))
                .andExpect(content().json("{\"prefixes\":[\"profile-pictures/user_1/a.png\"]}"))
                .andRespond(withSuccess());
        server.expect(requestTo(BASE + "/object/list/financas-archives"))
                .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));

        client("sb_secret_abc").deleteAll("profile-pictures/user_1/");

        server.verify();
    }

    @Test
    void construtor_semUrlOuChave_falhaComMensagemClara() {
        assertThatThrownBy(() -> new SupabaseStorageClient(RestClient.builder(), "", "k"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("SUPABASE_URL");
    }
}
