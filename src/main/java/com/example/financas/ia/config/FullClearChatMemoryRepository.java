package com.example.financas.ia.config;

import org.springframework.ai.chat.memory.ChatMemoryRepository;
import org.springframework.ai.chat.messages.Message;
import redis.clients.jedis.RedisClient;

import java.util.List;

/**
 * O {@code RedisChatMemoryRepository} do Spring AI 2.0.0 apaga no maximo 10 mensagens por chamada (a busca usa o limite
 * padrao do Jedis): com mais que isso, sobrava historico depois de apagar (ver {@code ChatMemoryRedisIT}). Aqui a remocao
 * se repete ate nao restar nenhuma, tambem antes de regravar a janela.
 */
class FullClearChatMemoryRepository implements ChatMemoryRepository {

    static final int MAX_ROUNDS = 200;

    private final ChatMemoryRepository delegate;
    private final RedisClient redis;
    private final String keyPrefix;

    FullClearChatMemoryRepository(ChatMemoryRepository delegate, RedisClient redis, String keyPrefix) {
        this.delegate = delegate;
        this.redis = redis;
        this.keyPrefix = keyPrefix;
    }

    @Override
    public List<String> findConversationIds() {
        return this.delegate.findConversationIds();
    }

    @Override
    public List<Message> findByConversationId(String conversationId) {
        return this.delegate.findByConversationId(conversationId);
    }

    @Override
    public void saveAll(String conversationId, List<Message> messages) {
        this.deleteMessages(conversationId);
        this.delegate.saveAll(conversationId, messages);
    }

    @Override
    public void deleteByConversationId(String conversationId) {
        this.deleteMessages(conversationId);
        // Contador de ordem que o repositorio cria por conversa (mesmo formato de chave dele) e nunca apaga.
        this.redis.del(this.keyPrefix + "counter:" + conversationId.replace(":", "\\:"));
    }

    private void deleteMessages(String conversationId) {
        for (int round = 0; round < MAX_ROUNDS; round++) {
            this.delegate.deleteByConversationId(conversationId);
            if (this.delegate.findByConversationId(conversationId).isEmpty()) {
                return;
            }
        }
        // Falha explicita: na purga da conta, desfaz a transacao e o job tenta de novo.
        throw new IllegalStateException("Memoria do chat nao foi apagada por completo");
    }
}
