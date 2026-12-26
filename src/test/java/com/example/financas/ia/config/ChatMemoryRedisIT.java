package com.example.financas.ia.config;

import com.example.financas.ia.service.AiAgent;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.model.chat.memory.redis.autoconfigure.RedisChatMemoryAutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.GenericContainer;
import redis.clients.jedis.RedisClient;

import java.util.List;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.fail;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.mock;

/** Memoria do chat num Redis 8 real (busca e JSON), com os beans de producao de {@link ChatMemoryConfig}. */
class ChatMemoryRedisIT {

    private static final int WINDOW = 28;

    private static GenericContainer<?> redis;

    private final UUID userId = UUID.randomUUID();
    private final String conversation = AiAgent.ACCOUNTS.conversationId(userId);

    @BeforeAll
    static void startRedis() {
        boolean docker = DockerClientFactory.instance().isDockerAvailable();
        if (!docker && System.getenv("CI") != null) {
            fail("Docker indisponivel no CI: os testes de integracao nao podem ser pulados");
        }
        assumeTrue(docker, "Docker indisponivel: teste de integracao ignorado");
        redis = new GenericContainer<>("redis:8").withExposedPorts(6379);
        redis.start();
    }

    @AfterAll
    static void stopRedis() {
        if (redis != null) {
            redis.stop();
        }
    }

    private void withMemory(BiConsumer<ChatMemory, RedisClient> test) {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(RedisChatMemoryAutoConfiguration.class))
                .withBean(ChatClient.Builder.class, () -> mock(ChatClient.Builder.class, RETURNS_SELF))
                .withUserConfiguration(ChatMemoryConfig.class)
                .withPropertyValues("spring.data.redis.host=" + redis.getHost(),
                        "spring.data.redis.port=" + redis.getMappedPort(6379),
                        "spring.ai.chat.memory.redis.initialize-schema=true",
                        "spring.ai.chat.memory.redis.time-to-live=PT1H")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    test.accept(context.getBean(ChatMemory.class), context.getBean(RedisClient.class));
                });
    }

    private static List<Message> messages(int count) {
        return IntStream.range(0, count).<Message>mapToObj(i -> new UserMessage("mensagem " + i)).toList();
    }

    @Test
    void clear_janelaCheia_apagaTudoInclusiveOContador() {
        withMemory((memory, client) -> {
            memory.add(conversation, messages(WINDOW));
            assertThat(memory.get(conversation)).hasSize(WINDOW);

            memory.clear(conversation);

            assertThat(memory.get(conversation)).isEmpty();
            assertThat(client.keys("*" + userId + "*")).isEmpty();
        });
    }

    @Test
    void add_maisDeDezMensagens_naoRepeteNemPassaDaJanela() {
        withMemory((memory, client) -> {
            for (Message message : messages(WINDOW + 4)) {
                memory.add(conversation, message);
            }

            assertThat(memory.get(conversation)).extracting(Message::getText)
                    .doesNotHaveDuplicates().hasSize(WINDOW)
                    .startsWith("mensagem 4").endsWith("mensagem " + (WINDOW + 3));
            // No Redis ficam so as mensagens da janela e o contador da conversa.
            assertThat(client.keys("*" + userId + "*")).hasSize(WINDOW + 1);
        });
    }

    @Test
    void clear_umAgente_mantemOOutroNosDoisSentidos() {
        String investments = AiAgent.INVESTMENTS.conversationId(userId);
        withMemory((memory, client) -> {
            memory.add(conversation, messages(12));
            memory.add(investments, messages(15));
            memory.clear(conversation);
            assertThat(memory.get(conversation)).isEmpty();
            assertThat(memory.get(investments)).hasSize(15);

            memory.add(conversation, messages(12));
            memory.clear(investments);
            assertThat(memory.get(investments)).isEmpty();
            assertThat(memory.get(conversation)).hasSize(12);
        });
    }

    @Test
    void clear_umUsuario_mantemODoOutro() {
        String other = AiAgent.ACCOUNTS.conversationId(UUID.randomUUID());
        withMemory((memory, client) -> {
            memory.add(conversation, messages(12));
            memory.add(other, messages(12));

            memory.clear(conversation);

            assertThat(memory.get(conversation)).isEmpty();
            assertThat(memory.get(other)).hasSize(12);
        });
    }
}
