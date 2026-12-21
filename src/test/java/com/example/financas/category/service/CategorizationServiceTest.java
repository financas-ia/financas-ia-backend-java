package com.example.financas.category.service;

import com.example.financas.category.domain.entity.Category;
import com.example.financas.category.domain.entity.CategoryKind;
import com.example.financas.ia.config.AiProperties;
import com.example.financas.ia.ratelimit.AiRateLimiter;
import com.example.financas.pluggy.domain.entity.TransactionType;
import com.example.financas.shared.exception.ServiceUnavailableException;
import com.example.financas.shared.exception.TooManyRequestsException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CategorizationServiceTest {

    @Mock
    private RuleBasedCategorizationProvider ruleProvider;
    @Mock
    private GeminiCategorizationProvider geminiProvider;
    @Mock
    private CategoryCandidates candidates;
    @Mock
    private AiRateLimiter rateLimiter;
    @Mock
    private StringRedisTemplate redis;
    @Mock
    private ValueOperations<String, String> ops;

    private CategorizationService service;
    private final UUID userId = UUID.randomUUID();
    private final Map<String, String> store = new HashMap<>();
    private CategorySuggestion ai;
    private Category category;

    @BeforeEach
    void setup() {
        AiProperties props = new AiProperties(Duration.ofSeconds(5), null, null,
                new AiProperties.Categorization(Duration.ofDays(30), new AiProperties.RateLimit(60, Duration.ofHours(1))));
        service = new CategorizationService(ruleProvider, geminiProvider, candidates, rateLimiter, redis, props);
        category = new Category();
        category.setId(UUID.randomUUID());
        category.setName("Pets");
        category.setKind(CategoryKind.EXPENSE);
        category.setActive(true);
        ai = new CategorySuggestion(category.getId(), "Pets", CategorySuggestion.Source.AI);
        lenient().when(redis.opsForValue()).thenReturn(ops);
        lenient().when(ops.get(anyString())).thenAnswer(i -> store.get(i.getArgument(0)));
        lenient().doAnswer(i -> {
            store.put(i.getArgument(0), i.getArgument(1));
            return null;
        }).when(ops).set(anyString(), anyString(), any(Duration.class));
        lenient().when(ruleProvider.suggest(any(), any(), any())).thenReturn(Optional.empty());
        lenient().when(candidates.list(userId, null)).thenReturn(List.of(category));
    }

    @Test
    void suggest_comRegra_naoChamaGeminiNemRateLimit() {
        CategorySuggestion rule = new CategorySuggestion(category.getId(), "Pets", CategorySuggestion.Source.RULE);
        when(ruleProvider.suggest(userId, "racao", null)).thenReturn(Optional.of(rule));

        assertThat(service.suggest(userId, "racao", null)).contains(rule);

        verifyNoInteractions(geminiProvider, rateLimiter, redis);
    }

    @Test
    void suggest_semRegra_chamaGeminiECacheia() {
        when(geminiProvider.suggest(userId, "racao", null)).thenReturn(Optional.of(ai));

        assertThat(service.suggest(userId, "racao", null)).contains(ai);

        verify(rateLimiter).check(userId, "categorize", 60, Duration.ofHours(1));
        verify(ops).set(anyString(), eq(category.getId().toString()), eq(Duration.ofDays(30)));
        assertThat(store.keySet()).allMatch(k -> k.startsWith("ai:cat:" + userId + ":"));
    }

    @Test
    void suggest_mesmaDescricaoDuasVezes_geminiUmaVez() {
        when(geminiProvider.suggest(userId, "racao", null)).thenReturn(Optional.of(ai));

        service.suggest(userId, "racao", null);
        Optional<CategorySuggestion> second = service.suggest(userId, "Ração 12345", null);

        assertThat(second).contains(ai);
        verify(geminiProvider, times(1)).suggest(any(), any(), any());
        verify(rateLimiter, times(1)).check(any(), anyString(), org.mockito.ArgumentMatchers.anyInt(), any());
    }

    @Test
    void suggest_semSugestao_cacheiaNegativoComTtlCurto() {
        when(geminiProvider.suggest(userId, "xyz", null)).thenReturn(Optional.empty());

        assertThat(service.suggest(userId, "xyz", null)).isEmpty();
        assertThat(service.suggest(userId, "xyz", null)).isEmpty();

        verify(ops).set(anyString(), eq("-"), eq(Duration.ofHours(1)));
        verify(geminiProvider, times(1)).suggest(any(), any(), any());
    }

    @Test
    void suggest_cacheComCategoriaQueSaiuDaLista_voltaAChamarGemini() {
        when(geminiProvider.suggest(userId, "racao", null)).thenReturn(Optional.of(ai));
        service.suggest(userId, "racao", null);
        when(candidates.list(userId, null)).thenReturn(List.of());

        service.suggest(userId, "racao", null);

        verify(geminiProvider, times(2)).suggest(any(), any(), any());
    }

    @Test
    void suggest_limiteExcedido_propaga429SemChamarGemini() {
        doThrow(new TooManyRequestsException("limite", 30)).when(rateLimiter).check(any(), anyString(), org.mockito.ArgumentMatchers.anyInt(), any());

        assertThatThrownBy(() -> service.suggest(userId, "racao", null)).isInstanceOf(TooManyRequestsException.class);
        verify(geminiProvider, never()).suggest(any(), any(), any());
    }

    @Test
    void suggest_geminiEmFalha_semSugestaoENaoCacheia() {
        when(geminiProvider.suggest(any(), any(), any())).thenThrow(new ServiceUnavailableException("x"));

        assertThat(service.suggest(userId, "racao", null)).isEmpty();
        verify(ops, never()).set(anyString(), anyString(), any(Duration.class));
    }

    @Test
    void suggest_redisDoRateLimitFora_semSugestao() {
        doThrow(new ServiceUnavailableException("x")).when(rateLimiter).check(any(), anyString(), org.mockito.ArgumentMatchers.anyInt(), any());
        assertThat(service.suggest(userId, "racao", null)).isEmpty();
    }

    @Test
    void suggest_redisDoCacheFora_tratadoComoMiss() {
        when(ops.get(anyString())).thenThrow(new RedisConnectionFailureException("down"));
        doThrow(new RedisConnectionFailureException("down")).when(ops).set(anyString(), anyString(), any(Duration.class));
        when(geminiProvider.suggest(userId, "racao", null)).thenReturn(Optional.of(ai));

        assertThat(service.suggest(userId, "racao", null)).contains(ai);
    }

    @Test
    void suggest_descricaoSoComDadoPessoal_semSugestaoSemChamarGemini() {
        assertThat(service.suggest(userId, "a@b.com", null)).isEmpty();
        verifyNoInteractions(geminiProvider, rateLimiter);
    }

    @Test
    void suggest_cacheEscopadoPorUsuarioETipo() {
        UUID other = UUID.randomUUID();
        when(geminiProvider.suggest(any(), any(), any())).thenReturn(Optional.of(ai));

        service.suggest(userId, "racao", null);
        service.suggest(other, "racao", TransactionType.DEBIT);

        verify(geminiProvider, times(2)).suggest(any(), any(), any());
        assertThat(store).hasSize(2);
    }
}
