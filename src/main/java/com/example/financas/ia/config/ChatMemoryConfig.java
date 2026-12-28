package com.example.financas.ia.config;

import org.springframework.ai.chat.client.AdvisorParams;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.MessageChatMemoryAdvisor;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.memory.MessageWindowChatMemory;
import org.springframework.ai.chat.memory.repository.redis.RedisChatMemoryConfig;
import org.springframework.ai.chat.memory.repository.redis.RedisChatMemoryRepository;
import org.springframework.ai.model.chat.memory.redis.autoconfigure.RedisChatMemoryProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.data.redis.autoconfigure.DataRedisProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;
import redis.clients.jedis.DefaultJedisClientConfig;
import redis.clients.jedis.JedisClientConfig;
import redis.clients.jedis.RedisClient;

@Configuration
@EnableConfigurationProperties(DataRedisProperties.class)
public class ChatMemoryConfig {

    // Substitui o cliente da autoconfiguracao, que so aceita host e porta: usa a mesma conexao de
    // spring.data.redis.* (usuario, senha e TLS) do restante da aplicacao.
    @Bean
    public RedisClient redisClient(DataRedisProperties redis) {
        return RedisClient.builder()
                .hostAndPort(redis.getHost(), redis.getPort())
                .clientConfig(clientConfig(redis))
                .build();
    }

    static JedisClientConfig clientConfig(DataRedisProperties redis) {
        return DefaultJedisClientConfig.builder()
                .user(StringUtils.hasText(redis.getUsername()) ? redis.getUsername() : null)
                .password(StringUtils.hasText(redis.getPassword()) ? redis.getPassword() : null)
                .ssl(redis.getSsl().isEnabled())
                .build();
    }

    // A autoconfiguracao do Spring AI nao cria o repositorio quando ja existe um bean ChatMemory (o de baixo),
    // entao ele e declarado aqui, com as propriedades spring.ai.chat.memory.redis.* e o cliente acima.
    @Bean
    public RedisChatMemoryRepository redisChatMemoryRepository(RedisClient redisClient,
                                                               RedisChatMemoryProperties properties) {
        RedisChatMemoryRepository.Builder builder = RedisChatMemoryRepository.builder().jedisClient(redisClient);
        if (StringUtils.hasText(properties.getIndexName())) {
            builder.indexName(properties.getIndexName());
        }
        if (StringUtils.hasText(properties.getKeyPrefix())) {
            builder.keyPrefix(properties.getKeyPrefix());
        }
        if (properties.getTimeToLive() != null) {
            builder.timeToLive(properties.getTimeToLive());
        }
        if (properties.getInitializeSchema() != null) {
            builder.initializeSchema(properties.getInitializeSchema());
        }
        return builder.build();
    }

    @Bean
    public ChatMemory chatMemory(RedisChatMemoryRepository redisChatMemoryRepository, RedisClient redisClient,
                                 RedisChatMemoryProperties properties) {
        String keyPrefix = StringUtils.hasText(properties.getKeyPrefix())
                ? properties.getKeyPrefix() : RedisChatMemoryConfig.DEFAULT_KEY_PREFIX;
        return MessageWindowChatMemory.builder()
                .chatMemoryRepository(new FullClearChatMemoryRepository(redisChatMemoryRepository, redisClient, keyPrefix))
                .maxMessages(28)
                .build();
    }

    @Bean
    public ChatClient chatClient(ChatClient.Builder builder, ChatMemory chatMemory) {
        return builder
                .defaultAdvisors(MessageChatMemoryAdvisor.builder(new AnsweredTurnsChatMemory(chatMemory)).build())
                .defaultAdvisors(AdvisorParams.ENABLE_NATIVE_STRUCTURED_OUTPUT)
                .build();
    }
}
