package com.example.financas.category.service;

import com.example.financas.category.domain.entity.Category;
import com.example.financas.ia.config.AiProperties;
import com.example.financas.ia.ratelimit.AiRateLimiter;
import com.example.financas.pluggy.domain.entity.TransactionType;
import com.example.financas.shared.exception.ServiceUnavailableException;
import com.example.financas.shared.exception.TooManyRequestsException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Sugestao de categoria (nunca aplicada, nada e gravado): regra aprendida -> cache -> rate limit -> Gemini.
 * Nao e transacional: regra e categorias sao lidas em transacoes curtas proprias e o Gemini roda fora de transacao.
 *
 * <p>Cache Redis {@code ai:cat:<userId>:<hash(descricao sanitizada|tipo)>}, por usuario (as categorias variam),
 * guarda o id da categoria ou {@value #NONE} ("sem sugestao", TTL curto). Redis fora do ar e cache miss. Falha do
 * Gemini (ou do Redis do rate limit) nao e cacheada e vira "sem sugestao" (sugestao e opcional); limite excedido
 * propaga 429. Regra e cache nao consomem cota. Texto sanitizado vago (ex.: transferencia reduzida a "pix") nao vai a
 * IA nem ao cache. O "sem sugestao" do lote fica em chave propria ({@code ai:cat:batch:...}) e nao afeta a sugestao
 * individual; os positivos sao compartilhados.
 */
@Service
public class CategorizationService {

    private static final Logger log = LoggerFactory.getLogger(CategorizationService.class);

    static final String BUCKET = "categorize";
    static final String BATCH_BUCKET = "categorize-batch";
    static final String NONE = "-";
    static final Duration NONE_TTL = Duration.ofHours(1);

    private final RuleBasedCategorizationProvider ruleProvider;
    private final GeminiCategorizationProvider geminiProvider;
    private final CategoryCandidates candidates;
    private final AiRateLimiter rateLimiter;
    private final StringRedisTemplate redis;
    private final AiProperties properties;
    private final DescriptionClassifier classifier;

    public CategorizationService(RuleBasedCategorizationProvider ruleProvider,
                                 GeminiCategorizationProvider geminiProvider,
                                 CategoryCandidates candidates,
                                 AiRateLimiter rateLimiter,
                                 StringRedisTemplate redis,
                                 AiProperties properties,
                                 DescriptionClassifier classifier) {
        this.ruleProvider = ruleProvider;
        this.geminiProvider = geminiProvider;
        this.candidates = candidates;
        this.rateLimiter = rateLimiter;
        this.redis = redis;
        this.properties = properties;
        this.classifier = classifier;
    }

    public Optional<CategorySuggestion> suggest(UUID userId, String description, TransactionType type) {
        Optional<CategorySuggestion> rule = ruleProvider.suggest(userId, description, type);
        if (rule.isPresent()) {
            return rule;
        }
        String key = DescriptionSanitizer.sanitize(description);
        if (saysNothing(key)) {
            return Optional.empty();
        }
        String cacheKey = cacheKey(userId, key, type);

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

    /** Descricao e tipo de um item do lote. */
    public record Query(String description, TransactionType type) {
    }

    /**
     * Sugestoes na ordem do pedido. {@code aiAvailable} falso: ao menos um item dependia da IA e ela nao foi
     * consultada (fora do ar, ou cota esgotada depois da primeira chamada deste pedido).
     */
    public record BatchResult(List<Optional<CategorySuggestion>> suggestions, boolean aiAvailable) {
    }

    /**
     * Como {@link #suggest}, para varios itens: regra, cache e no maximo uma chamada ao Gemini por tipo (DEBIT antes de
     * CREDIT), cada uma consumindo uma unidade da cota de lote. Descricoes sanitizadas iguais vao uma vez. "Outros" e
     * sempre "sem sugestao". Cota esgotada antes de qualquer chamada propaga 429; depois da primeira, o que ja foi
     * obtido e devolvido com {@code aiAvailable} falso. Nao e transacional.
     */
    public BatchResult suggestBatch(UUID userId, List<Query> queries) {
        List<Optional<CategorySuggestion>> suggestions =
                new ArrayList<>(Collections.nCopies(queries.size(), Optional.empty()));
        // Por tipo: descricao sanitizada -> posicoes do pedido que dependem da IA.
        Map<TransactionType, Map<String, List<Integer>>> pending = new EnumMap<>(TransactionType.class);
        Map<TransactionType, List<Category>> categories = new EnumMap<>(TransactionType.class);
        for (int i = 0; i < queries.size(); i++) {
            Query query = queries.get(i);
            TransactionType type = query.type();
            Optional<CategorySuggestion> rule = ruleProvider.suggest(userId, query.description(), type);
            if (rule.isPresent()) {
                suggestions.set(i, rule);
                continue;
            }
            String text = DescriptionSanitizer.sanitize(query.description());
            if (saysNothing(text)) {
                continue;
            }
            String cached = readCache(cacheKey(userId, text, type));
            if (NONE.equals(cached) || Category.OTHERS_ID.toString().equals(cached)) {
                continue;
            }
            List<Category> list = categories.computeIfAbsent(type, t -> candidates.list(userId, t).stream()
                    .filter(c -> !Category.OTHERS_ID.equals(c.getId()))
                    .toList());
            Optional<CategorySuggestion> hit = list.stream()
                    .filter(c -> c.getId().toString().equals(cached))
                    .findFirst()
                    .map(CategorizationService::fromAi);
            if (hit.isPresent()) {
                suggestions.set(i, hit);
            } else if (!list.isEmpty() && readCache(batchNoneKey(userId, text, type)) == null) {
                pending.computeIfAbsent(type, t -> new LinkedHashMap<>())
                        .computeIfAbsent(text, t -> new ArrayList<>())
                        .add(i);
            }
        }
        return new BatchResult(suggestions, askAi(userId, pending, categories, suggestions));
    }

    /** Preenche as sugestoes pendentes; devolve falso se a IA deixou de ser consultada. */
    private boolean askAi(UUID userId, Map<TransactionType, Map<String, List<Integer>>> pending,
                          Map<TransactionType, List<Category>> categories,
                          List<Optional<CategorySuggestion>> suggestions) {
        AiProperties.Categorization config = properties.categorization();
        boolean called = false;
        for (TransactionType type : List.of(TransactionType.DEBIT, TransactionType.CREDIT)) {
            Map<String, List<Integer>> group = pending.get(type);
            if (group == null) {
                continue;
            }
            List<String> texts = List.copyOf(group.keySet());
            try {
                rateLimiter.check(userId, BATCH_BUCKET, config.batchRateLimit().max(),
                        config.batchRateLimit().window());
                called = true;
                Map<Integer, Optional<Category>> answers = geminiProvider.chooseBatch(texts, categories.get(type));
                answers.forEach((index, category) -> {
                    String text = texts.get(index);
                    if (category.isEmpty()) {
                        writeCache(batchNoneKey(userId, text, type), NONE, NONE_TTL);
                        return;
                    }
                    Category c = category.get();
                    writeCache(cacheKey(userId, text, type), c.getId().toString(), config.cacheTtl());
                    group.get(text).forEach(i -> suggestions.set(i, Optional.of(fromAi(c))));
                });
            } catch (TooManyRequestsException ex) {
                if (!called) {
                    throw ex;
                }
                return false;
            } catch (ServiceUnavailableException ex) {
                log.warn("Category suggestion unavailable: {}", ex.getClass().getSimpleName());
                return false;
            }
        }
        return true;
    }

    /** Vazio ou so palavras genericas: a IA nao teria como distinguir um gasto do outro. */
    private boolean saysNothing(String sanitized) {
        return classifier.classify(sanitized).filter(CautionReason.VAGUE::equals).isPresent();
    }

    private static String batchNoneKey(UUID userId, String text, TransactionType type) {
        return "ai:cat:batch:" + userId + ":" + hash(text + "|" + type);
    }

    private static CategorySuggestion fromAi(Category category) {
        return new CategorySuggestion(category.getId(), category.getName(), CategorySuggestion.Source.AI);
    }

    private static String cacheKey(UUID userId, String text, TransactionType type) {
        return "ai:cat:" + userId + ":" + hash(text + "|" + type);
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
