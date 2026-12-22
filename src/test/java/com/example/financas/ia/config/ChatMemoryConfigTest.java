package com.example.financas.ia.config;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.memory.repository.redis.RedisChatMemoryRepository;
import org.springframework.ai.model.chat.memory.autoconfigure.ChatMemoryAutoConfiguration;
import org.springframework.ai.model.chat.memory.redis.autoconfigure.RedisChatMemoryAutoConfiguration;
import org.springframework.ai.model.chat.memory.redis.autoconfigure.RedisChatMemoryProperties;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.io.support.ResourcePropertySource;
import redis.clients.jedis.RedisClient;

import java.io.IOException;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.mock;

class ChatMemoryConfigTest {

    // Sem mockar o repositorio: e a ausencia dele que impedia a aplicacao de subir.
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(RedisChatMemoryAutoConfiguration.class,
                    ChatMemoryAutoConfiguration.class))
            .withBean(ChatClient.Builder.class, () -> mock(ChatClient.Builder.class, RETURNS_SELF))
            .withUserConfiguration(ChatMemoryConfig.class)
            .withPropertyValues("spring.ai.chat.memory.redis.initialize-schema=false");

    @Test
    void contexto_comChatMemoryProprio_criaRepositorioRedis() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(RedisChatMemoryRepository.class);
            assertThat(context).hasSingleBean(ChatMemory.class);
            assertThat(context).hasSingleBean(RedisClient.class);
        });
    }

    @Test
    void applicationProperties_variaveisDeRedis_chegamNaMemoriaDoChat() throws IOException {
        ResourcePropertySource application = new ResourcePropertySource("classpath:application.properties");

        runner.withInitializer(context -> context.getEnvironment().getPropertySources().addLast(application))
                .withPropertyValues("SPRING_DATA_REDIS_HOST=redis-interno", "SPRING_DATA_REDIS_PORT=6380",
                        "SPRING_AI_CHAT_MEMORY_REDIS_TTL=PT1H")
                .run(context -> {
                    RedisChatMemoryProperties properties = context.getBean(RedisChatMemoryProperties.class);
                    assertThat(properties.getHost()).isEqualTo("redis-interno");
                    assertThat(properties.getPort()).isEqualTo(6380);
                    assertThat(properties.getTimeToLive()).isEqualTo(Duration.ofHours(1));
                });
    }
}
