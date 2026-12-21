package com.example.financas.category.service;

import com.example.financas.category.domain.entity.Category;
import com.example.financas.ia.config.AiProperties;
import com.example.financas.ia.ratelimit.AiRateLimiter;
import com.example.financas.pluggy.domain.entity.TransactionType;
import com.example.financas.shared.exception.ServiceUnavailableException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Sugestao de categoria (nunca aplicada, nada e gravado): regra aprendida -> cache -> rate limit -> Gemini.
 * Nao e transacional: regra e categorias sao lidas em transacoes curtas proprias e o Gemini roda fora de transacao.
 *
 * <p>Cache Redis {@code ai:cat:<userId>:<hash(descricao sanitizada|tipo)>}, por usuario (as categorias variam),
 * guarda o id da categoria ou {@value #NONE} ("sem sugestao", TTL curto). Redis fora do ar e cache miss. Falha do
 * Gemini (ou do Redis do rate limit) nao e cacheada e vira "sem sugestao" (sugestao e opcional); limite excedido
 * propaga 429. Regra e cache nao consomem cota.
 */
@Service
public class CategorizationService {

    private static final Logger log = LoggerFactory.getLogger(CategorizationService.class);

    static final String BUCKET = "categorize";
    static final String NONE = "-";
    static final Duration NONE_TTL = Duration.ofHours(1);

    private final RuleBasedCategorizationProvider ruleProvider;
    private final GeminiCategorizationProvider geminiProvider;
    private final CategoryCandidates candidates;
    private final AiRateLimiter rateLimiter;
    private final StringRedisTemplate redis;
    private final AiProperties properties;

    public CategorizationService(RuleBasedCategorizationProvider ruleProvider,
                                 GeminiCategorizationProvider geminiProvider,
                                 CategoryCandidates candidates,
                                 AiRateLimiter rateLimiter,
                                 StringRedisTemplate redis,
                                 AiProperties properties) {
        this.ruleProvider = ruleProvider;
        this.geminiProvider = geminiProvider;
        this.candidates = candidates;
        this.rateLimiter = rateLimiter;
        this.redis = redis;
        this.properties = properties;
    }

    public Optional<CategorySuggestion> suggest(UUID userId, String description, TransactionType type) {
        Optional<CategorySuggestion> rule = ruleProvider.suggest(userId, description, type);
        if (rule.isPresent()) {
            return rule;
        }
        String key = DescriptionSanitizer.sanitize(description);
        if (key.isEmpty()) {
            return Optional.empty();
        }
        String cacheKey = "ai:cat:" + userId + ":" + hash(key + "|" + type);

        String cached = readCache(cacheKey);
        if (NONE.equals(cached)) {
            return Optional.empty();
        }
        if (cached != null) {
            Optional<CategorySuggestion> hit = fromCache(userId, type, cached);
            if (hit.isPresent()) {
                return hit;
            }
        }

        AiProperties.Categorization config = properties.categorization();
        try {
            rateLimiter.check(userId, BUCKET, config.rateLimit().max(), config.rateLimit().window());
            Optional<CategorySuggestion> ai = geminiProvider.suggest(userId, description, type);
            writeCache(cacheKey, ai.map(s -> s.categoryId().toString()).orElse(NONE),
                    ai.isPresent() ? config.cacheTtl() : NONE_TTL);
            return ai;
        } catch (ServiceUnavailableException ex) {
            log.warn("Category suggestion unavailable: {}", ex.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    private Optional<CategorySuggestion> fromCache(UUID userId, TransactionType type, String cached) {
        UUID id;
        try {
            id = UUID.fromString(cached);
        } catch (IllegalArgumentException ex) {
            return Optional.empty();
        }
        List<Category> list = candidates.list(userId, type);
        return list.stream().filter(c -> c.getId().equals(id)).findFirst()
                .map(c -> new CategorySuggestion(c.getId(), c.getName(), CategorySuggestion.Source.AI));
    }

    private String readCache(String key) {
        try {
            return redis.opsForValue().get(key);
        } catch (DataAccessException ex) {
            log.warn("Category cache read failed: {}", ex.getClass().getSimpleName());
            return null;
        }
    }

    private void writeCache(String key, String value, Duration ttl) {
        try {
            redis.opsForValue().set(key, value, ttl);
        } catch (DataAccessException ex) {
            log.warn("Category cache write failed: {}", ex.getClass().getSimpleName());
        }
    }

    private static String hash(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
