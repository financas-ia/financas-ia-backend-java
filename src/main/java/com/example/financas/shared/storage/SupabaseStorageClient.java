package com.example.financas.shared.storage;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.io.InputStream;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * Supabase Storage pela API REST propria. O bucket ({@code financas-archives}, publico) e criado no painel. A chave
 * secreta nunca vai para log nem para mensagem de erro.
 */
@Component
@ConditionalOnProperty(name = "storage.provider", havingValue = "supabase")
public class SupabaseStorageClient implements PhotoStorage {

    private static final int PAGE_SIZE = 100;
    private static final int MAX_PAGES = 100;

    private final RestClient restClient;
    private final String baseUrl;

    @Autowired
    public SupabaseStorageClient(@Value("${supabase.url:}") String url,
                                 @Value("${supabase.service-key:}") String key) {
        this(RestClient.builder().requestFactory(requestFactory()), url, key);
    }

    SupabaseStorageClient(RestClient.Builder builder, String url, String key) {
        if (url == null || url.isBlank() || key == null || key.isBlank()) {
            throw new IllegalStateException("storage.provider=supabase exige SUPABASE_URL e SUPABASE_SERVICE_KEY");
        }
        this.baseUrl = url.trim().replaceAll("/+$", "") + "/storage/v1";
        String secret = key.trim();
        builder.baseUrl(baseUrl).defaultHeader("apikey", secret);
        // As chaves antigas (service_role) sao JWT e vao tambem como Bearer; as novas (sb_secret_) so em apikey.
        if (!secret.startsWith("sb_")) {
            builder.defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + secret);
        }
        this.restClient = builder.build();
    }

    private static JdkClientHttpRequestFactory requestFactory() {
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build());
        factory.setReadTimeout(Duration.ofSeconds(30));
        return factory;
    }

    @Override
    public String upload(String path, InputStream content, long size, String contentType) throws IOException {
        restClient.post()
                .uri("/object/" + BUCKET_NAME + "/" + path)
                .contentType(MediaType.parseMediaType(contentType))
                .body(content.readAllBytes())
                .retrieve()
                .toBodilessEntity();
        return baseUrl + "/object/public/" + BUCKET_NAME + "/" + path;
    }

    @Override
    public void deleteAll(String folder) {
        String prefix = folder.replaceAll("/+$", "");
        // Cada pagina apagada sai da listagem, entao a leitura e sempre do inicio.
        for (int page = 0; page < MAX_PAGES; page++) {
            List<StoredObject> objects = restClient.post()
                    .uri("/object/list/" + BUCKET_NAME)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("prefix", prefix, "limit", PAGE_SIZE, "offset", 0))
                    .retrieve()
                    .body(new ParameterizedTypeReference<List<StoredObject>>() {
                    });
            if (objects == null || objects.isEmpty()) {
                return;
            }
            List<String> paths = objects.stream().map(o -> prefix + "/" + o.name()).toList();
            restClient.method(HttpMethod.DELETE)
                    .uri("/object/" + BUCKET_NAME)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("prefixes", paths))
                    .retrieve()
                    .toBodilessEntity();
        }
        throw new IllegalStateException("Ainda ha objetos na pasta depois de " + MAX_PAGES + " paginas");
    }

    /** Falha se o bucket nao existe ou a chave nao tem acesso (usado pelo health). */
    void checkBucket() {
        restClient.get().uri("/bucket/" + BUCKET_NAME).retrieve().toBodilessEntity();
    }

    private record StoredObject(String name) {
    }
}
