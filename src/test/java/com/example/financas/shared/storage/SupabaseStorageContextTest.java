package com.example.financas.shared.storage;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.memory.repository.redis.RedisChatMemoryRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import static org.assertj.core.api.Assertions.assertThat;

/** Com {@code storage.provider=supabase} a aplicacao sobe sem nada do MinIO. */
@SpringBootTest(properties = {
        "spring.config.import=",
        "storage.provider=supabase",
        "supabase.url=https://proj.supabase.co",
        "supabase.service-key=sb_secret_test"
})
@ActiveProfiles("test")
class SupabaseStorageContextTest {

    @MockitoBean
    private RedisChatMemoryRepository redisChatMemoryRepository;
    @MockitoBean
    private ChatMemory chatMemory;
    @MockitoBean
    private ChatClient chatClient;

    @Autowired
    private ApplicationContext context;

    @Test
    void providerSupabase_usaOClienteDoSupabaseSemBeansDoMinio() {
        assertThat(context.getBean(PhotoStorage.class)).isInstanceOf(SupabaseStorageClient.class);
        assertThat(context.containsBean("supabaseStorage")).isTrue();
        assertThat(context.containsBean("minio")).isFalse();
        assertThat(context.containsBean("minioClient")).isFalse();
    }
}
