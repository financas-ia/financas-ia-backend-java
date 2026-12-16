package com.example.financas;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.memory.repository.redis.RedisChatMemoryRepository;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

// Sem .env, sem segredos reais, sem Redis e sem Gemini: tudo vem de application-test.properties.
@SpringBootTest(properties = "spring.config.import=")
@ActiveProfiles("test")
class FinancasApplicationTests {

    @MockitoBean
    private RedisChatMemoryRepository redisChatMemoryRepository;

    @MockitoBean
    private ChatMemory chatMemory;

    @MockitoBean
    private ChatClient chatClient;

    @Test
    void contextLoads() {
    }

}
