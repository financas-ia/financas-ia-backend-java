package com.example.financas.ia.service;

import com.example.financas.ia.config.AiProperties;
import com.example.financas.ia.config.InvestmentAiProperties;
import com.example.financas.ia.domain.dto.CitedAssetDTO;
import com.example.financas.ia.domain.dto.InvestmentChatResponseDTO;
import com.example.financas.ia.ratelimit.AiRateLimiter;
import com.example.financas.investment.client.MarketCatalogProvider;
import com.example.financas.investment.domain.dto.AssetHistoryDTO;
import com.example.financas.investment.domain.dto.MentionedAssetsDTO;
import com.example.financas.investment.domain.entity.InvestmentPosition;
import com.example.financas.investment.domain.entity.MarketAsset;
import com.example.financas.investment.domain.entity.MarketIndicator;
import com.example.financas.investment.domain.enums.IndicatorCode;
import com.example.financas.investment.domain.enums.MarketAssetType;
import com.example.financas.investment.repository.InvestmentPositionRepository;
import com.example.financas.investment.repository.InvestorProfileRepository;
import com.example.financas.investment.repository.MarketAssetRepository;
import com.example.financas.investment.service.AssetHistoryService;
import com.example.financas.investment.service.EconomicIndicatorService;
import com.example.financas.investment.service.MarketCatalogService;
import com.example.financas.investment.service.MentionedAssetService;
import com.example.financas.investment.service.PortfolioAnalysisService;
import com.example.financas.pluggy.repository.TransactionsRepository;
import com.example.financas.shared.exception.TooManyRequestsException;
import com.example.financas.shared.exception.dto.BadRequestException;
import com.example.financas.user.domain.entity.User;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.MessageChatMemoryAdvisor;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.memory.InMemoryChatMemoryRepository;
import org.springframework.ai.chat.memory.MessageWindowChatMemory;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.transaction.PlatformTransactionManager;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** O chat de investimentos com o contexto real: so repositorios, fontes, modelo e Redis sao falsos. */
class InvestmentChatServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-28T15:00:00Z");

    private final InvestmentPositionRepository positions = mock(InvestmentPositionRepository.class);
    private final InvestorProfileRepository profiles = mock(InvestorProfileRepository.class);
    private final MarketAssetRepository assets = mock(MarketAssetRepository.class);
    private final AssetHistoryService history = mock(AssetHistoryService.class);
    private final EconomicIndicatorService indicators = mock(EconomicIndicatorService.class);
    private final ChatMemory memory = MessageWindowChatMemory.builder()
            .chatMemoryRepository(new InMemoryChatMemoryRepository()).maxMessages(28).build();

    private String lastPrompt;
    private String modelReply = "resposta";
    private int modelCalls;
    private ChatClient client;
    private AiProperties properties;
    private InvestmentChatService investments;
    private MentionedAssetService assetService;
    private User user;

    @BeforeEach
    void setup() {
        user = user();
        ChatModel model = prompt -> {
            modelCalls++;
            lastPrompt = prompt.getInstructions().stream().map(Message::getText).collect(Collectors.joining("\n"));
            return new ChatResponse(List.of(new Generation(new AssistantMessage(modelReply))));
        };
        client = ChatClient.builder(model).defaultAdvisors(MessageChatMemoryAdvisor.builder(memory).build()).build();
        properties = new AiProperties(Duration.ofSeconds(5),
                new AiProperties.Chat(1000, 800, new AiProperties.RateLimit(10, Duration.ofHours(1))), null, null);

        MarketCatalogProvider provider = mock(MarketCatalogProvider.class);
        when(provider.source()).thenReturn("brapi.dev");
        MarketAsset petr4 = new MarketAsset("PETR4", "Petroleo Brasileiro SA Pfd", "PETR4", MarketAssetType.STOCK, null,
                new BigDecimal("41.140000"), new BigDecimal("0.2400"), true, NOW, null);
        when(assets.findByCodeStartingWithAndTypeAndActiveTrue("PETR", MarketAssetType.STOCK)).thenReturn(List.of(petr4));
        when(history.history("PETR4")).thenReturn(new AssetHistoryDTO("PETR4", AssetHistoryDTO.Status.PENDING, List.of(),
                null, "brapi.dev"));
        assetService = new MentionedAssetService(assets, history, mock(MarketCatalogService.class), provider,
                mock(PlatformTransactionManager.class), Clock.fixed(NOW, ZoneOffset.UTC));
        investments = service(memory);
    }

    private static User user() {
        User user = new User();
        user.setId(UUID.randomUUID());
        return user;
    }

    /** {@code runnerMemory}: a memoria lida para o seguimento; o advisor usa sempre a que funciona. */
    private InvestmentChatService service(ChatMemory runnerMemory) {
        PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
        InvestmentContextBuilder builder = new InvestmentContextBuilder(positions, profiles,
                new PortfolioAnalysisService(positions, indicators, transactions, Clock.fixed(NOW, ZoneOffset.UTC)),
                indicators, assetService, transactions);
        return new InvestmentChatService(runner(runnerMemory),
                new InvestmentAiProperties(new InvestmentAiProperties.Chat(1000, 800,
                        new AiProperties.RateLimit(10, Duration.ofHours(1))), null), builder, new InvestmentPromptFactory());
    }

    @SuppressWarnings("unchecked")
    private AgentChatRunner runner(ChatMemory runnerMemory) {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        when(values.increment(anyString())).thenReturn(1L);
        when(redis.getExpire(anyString(), any(TimeUnit.class))).thenReturn(60L);
        return new AgentChatRunner(client, new AiRateLimiter(redis), new AiCallExecutor(properties, new SimpleMeterRegistry()),
                runnerMemory);
    }

    private void portfolio(User owner, String name, String balance) {
        InvestmentPosition p = new InvestmentPosition();
        p.setName(name);
        p.setType("FIXED_INCOME");
        p.setIssuer("Banco Sigiloso");
        p.setBalance(new BigDecimal(balance));
        p.setDueDate(LocalDate.of(2029, 1, 1));
        p.setSyncedAt(NOW);
        when(positions.findByUserIdAndDeletedAtIsNullOrderByBalanceDescIdAsc(owner.getId())).thenReturn(List.of(p));
    }

    @Test
    void chat_companyName_promptHasPriceChangeDateAndSource() {
        investments.chat("como está a petrobras", user);

        assertThat(lastPrompt).contains("Ativo PETR4", "R$ 41,14", "0,24%", "consultado em 28/12/2026", "brapi.dev",
                "sendo buscado");
        assertThat(modelCalls).isOne();
    }

    @Test
    void chat_replyQuotingTheContext_isKeptEvenWithoutTheCodeInTheQuestion() {
        modelReply = "PETR4 está em R$ 41,14, consultado em 28/12/2026, fonte brapi.dev";

        assertThat(investments.chat("como está a petrobras", user).reply()).isEqualTo(modelReply);
    }

    @Test
    void chat_replyWithCodeOutsideTheContext_isReplaced() {
        modelReply = "VALE3 está em alta";

        assertThat(investments.chat("como está a petrobras", user).reply()).contains("Não indico investimentos")
                .doesNotContain("VALE3");
    }

    @Test
    void chat_followUp_promptHasTheDataMarkedAsPrevious() {
        investments.chat("como está a petrobras", user);
        investments.chat("e nos últimos 3 meses?", user);

        assertThat(lastPrompt).contains("Citado em pergunta anterior", "Ativo PETR4", "R$ 41,14");
    }

    @Test
    void chat_assetCitedOnlyInAccountsChat_isNotBroughtAndAccountsGetNoMarketData() {
        FinancialContextBuilder financial = mock(FinancialContextBuilder.class);
        when(financial.build(user.getId())).thenReturn("Despesas: R$ 10,00");
        ChatService accounts = new ChatService(runner(memory), properties, financial, new ChatPromptFactory(),
                mock(TransactionsRepository.class));

        accounts.chat("como está a petrobras", user);
        assertThat(lastPrompt).doesNotContain("brapi.dev", "Ativo PETR4", "R$ 41,14");
        investments.chat("e nos últimos 3 meses?", user);

        assertThat(lastPrompt).doesNotContain("Ativo PETR4", "petrobras");
        verifyNoInteractions(history);
    }

    @Test
    void chat_memoryReadFails_continuesWithoutPreviousAsset() {
        ChatMemory broken = mock(ChatMemory.class);
        when(broken.get(anyString())).thenThrow(new IllegalStateException("redis"));

        assertThat(service(broken).chat("e nos últimos 3 meses?", user).reply()).isEqualTo("resposta");
        assertThat(lastPrompt).doesNotContain("Ativo PETR4");
    }

    @Test
    void chat_marketReadFails_continuesWithWarning() {
        when(assets.findByCodeStartingWithAndTypeAndActiveTrue(anyString(), any())).thenThrow(new IllegalStateException("banco"));

        assertThat(investments.chat("como está a petrobras", user).reply()).isEqualTo("resposta");
        assertThat(lastPrompt).contains("dados de mercado indisponíveis");
    }

    @Test
    void chat_storedIndicators_promptHasThem() {
        when(indicators.stored()).thenReturn(List.of(new MarketIndicator(IndicatorCode.SELIC_TARGET, 432,
                new BigDecimal("14.25"), LocalDate.of(2026, 12, 27), NOW)));

        investments.chat("quanto está a selic?", user);

        assertThat(lastPrompt).contains("Selic meta (% ao ano): 14,25, referência 27/12/2026, fonte Banco Central (SGS)");
    }

    @Test
    void chat_invalidMessageOrLimitExceeded_readsNothing() {
        assertThatThrownBy(() -> investments.chat(" ", user)).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> investments.chat("a".repeat(1001), user)).isInstanceOf(BadRequestException.class);

        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        when(values.increment(anyString())).thenReturn(11L);
        when(redis.getExpire(anyString(), any(TimeUnit.class))).thenReturn(60L);
        InvestmentContextBuilder builder = mock(InvestmentContextBuilder.class);
        ChatMemory unread = mock(ChatMemory.class);
        InvestmentChatService limited = new InvestmentChatService(new AgentChatRunner(client, new AiRateLimiter(redis),
                new AiCallExecutor(properties, new SimpleMeterRegistry()), unread),
                new InvestmentAiProperties(new InvestmentAiProperties.Chat(1000, 800,
                        new AiProperties.RateLimit(10, Duration.ofHours(1))), null), builder, new InvestmentPromptFactory());

        assertThatThrownBy(() -> limited.chat("como está a petrobras", user)).isInstanceOf(TooManyRequestsException.class);
        verifyNoInteractions(builder, unread, positions, profiles, assets, history, indicators);
    }

    private static MarketAsset stock(String code, String price, String change) {
        return new MarketAsset(code, "Petroleo Brasileiro SA", code, MarketAssetType.STOCK, null, new BigDecimal(price),
                new BigDecimal(change), true, NOW, null);
    }

    private void petrobrasWithTwoCodes() {
        when(assets.findByCodeStartingWithAndTypeAndActiveTrue("PETR", MarketAssetType.STOCK))
                .thenReturn(List.of(stock("PETR4", "41.14", "0.24"), stock("PETR3", "44.02", "-0.15")));
        when(history.history("PETR3")).thenReturn(new AssetHistoryDTO("PETR3", AssetHistoryDTO.Status.PENDING, List.of(),
                null, "brapi.dev"));
    }

    @Test
    void chat_replacedQuestionAboutAsset_answersWithTheAssetsAndOnePortfolioSentence() {
        petrobrasWithTwoCodes();
        portfolio(user, "CDB Prefixado", "10000.00");
        modelReply = "A Petrobras é uma ótima escolha";

        String answer = investments.chat("devo comprar petrobras?", user).reply();

        assertThat(answer).contains("- PETR3: R$ 44,02, variação do dia de -0,15%, consulta em 28/12/2026",
                        "- PETR4: R$ 41,14, variação do dia de 0,24%, consulta em 28/12/2026",
                        "Fonte: brapi.dev, que não informa a data do preço.",
                        "Na sua carteira, a maior posição representa 100,00% do total de R$ 10.000,00")
                .doesNotContain("Total:", "Maior emissor", "Banco Sigiloso");
        assertThat(memory.get(AiAgent.INVESTMENTS.conversationId(user.getId()))).extracting(Message::getText)
                .containsExactly("devo comprar petrobras?", answer);
    }

    @Test
    void chat_replacedReply_readsNothingAgain() {
        portfolio(user, "CDB", "1.00");
        modelReply = "A Petrobras é uma ótima escolha";

        investments.chat("devo comprar petrobras?", user);

        verify(positions).findByUserIdAndDeletedAtIsNullOrderByBalanceDescIdAsc(user.getId());
        verify(assets).findByCodeStartingWithAndTypeAndActiveTrue("PETR", MarketAssetType.STOCK);
        verify(history).history("PETR4");
    }

    @Test
    void chat_replacedFollowUp_doesNotShowTheInheritedAsset() {
        investments.chat("como está a petrobras", user);
        modelReply = "Considere diversificar a carteira";

        assertThat(investments.chat("e agora, o que faço?", user).reply()).doesNotContain("PETR4", "ativos que você citou")
                .contains("Ainda não há investimentos importados");
    }

    @Test
    void chat_nameWithoutCatalogCode_usesThePortfolioForm() {
        portfolio(user, "CDB", "1.00");
        modelReply = "A Vale é excelente";

        assertThat(investments.chat("como está a Vale?", user).reply()).contains("Total: R$ 1,00")
                .doesNotContain("ativos que você citou");
    }

    @Test
    void chat_marketUnavailableForCitedAsset_saysSoInTheFixedText() {
        when(assets.findByCodeStartingWithAndTypeAndActiveTrue(anyString(), any())).thenThrow(new IllegalStateException("banco"));
        modelReply = "A Petrobras é uma ótima escolha";

        assertThat(investments.chat("devo comprar petrobras?", user).reply())
                .contains("ativos que você citou", "Os dados de mercado estão indisponíveis agora.");
    }

    @Test
    void chat_marketUnavailableForInheritedAsset_usesThePortfolioForm() {
        investments.chat("como está a petrobras", user);
        when(assets.findByCodeStartingWithAndTypeAndActiveTrue(anyString(), any())).thenThrow(new IllegalStateException("banco"));
        portfolio(user, "CDB", "1.00");
        modelReply = "Considere diversificar a carteira";

        assertThat(investments.chat("e agora, o que faço?", user).reply()).contains("Total: R$ 1,00")
                .doesNotContain("indisponíveis", "ativos que você citou");
    }

    @Test
    void chat_codeOnlyInAssistantMessage_staysBlocked() {
        memory.add(AiAgent.INVESTMENTS.conversationId(user.getId()), List.of(new UserMessage("oi"),
                new AssistantMessage("- PETR4: R$ 41,14, variação do dia de 0,24%, consulta em 28/12/2026")));
        modelReply = "PETR4 está em R$ 41,14";

        assertThat(investments.chat("e agora?", user).reply()).contains("Não indico investimentos").doesNotContain("PETR4");
    }

    @Test
    void chat_followUp_looksOnlyAtTheThreeLastQuestions() {
        investments.chat("como está a petrobras", user);
        investments.chat("o que é CDB?", user);
        investments.chat("o que é LCI?", user);
        investments.chat("e nos últimos 3 meses?", user);
        assertThat(lastPrompt).contains("Ativo PETR4");

        investments.chat("e no ano?", user);

        assertThat(lastPrompt).doesNotContain("Ativo PETR4");
    }

    @Test
    void chat_softAdvice_answersWithOwnNumbersAndStoresOnlyThem() {
        portfolio(user, "CDB Prefixado", "10000.00");
        modelReply = "Considere diversificar a carteira";

        String answer = investments.chat("como melhoro minha carteira", user).reply();

        assertThat(answer).contains("dados de 28/12/2026", "Total: R$ 10.000,00", "CDB Prefixado, com 100,00%",
                "Maior emissor: 100,00%", "Mais de 1 ano: 100,00%").doesNotContain("Banco Sigiloso");
        assertThat(memory.get(AiAgent.INVESTMENTS.conversationId(user.getId()))).extracting(Message::getText)
                .containsExactly("como melhoro minha carteira", answer);

        modelReply = "resposta";
        investments.chat("o que é liquidez?", user);
        assertThat(lastPrompt).contains(answer).doesNotContain("Banco Sigiloso");
    }

    @Test
    void chat_twoUsers_eachGetsOnlyOwnNumbers() {
        User other = user();
        portfolio(user, "CDB A", "100.00");
        portfolio(other, "CDB B", "900.00");
        modelReply = "Considere diversificar a carteira";

        assertThat(investments.chat("e agora?", user).reply()).contains("R$ 100,00", "CDB A").doesNotContain("CDB B");
        assertThat(investments.chat("e agora?", other).reply()).contains("R$ 900,00", "CDB B").doesNotContain("CDB A");
    }

    @Test
    void chat_emptyPortfolio_usesItsOwnVersion() {
        modelReply = "Considere diversificar a carteira";

        assertThat(investments.chat("e agora?", user).reply()).contains("Ainda não há investimentos importados");
    }

    @Test
    void chat_twoAssetsCited_returnsBothInContextOrderWithSameValues() {
        petrobrasWithTwoCodes();

        List<CitedAssetDTO> cited = investments.chat("como está a petrobras", user).assets();

        assertThat(cited).extracting(CitedAssetDTO::code).containsExactly("PETR3", "PETR4");
        assertThat(lastPrompt.indexOf("Ativo PETR3")).isPositive().isLessThan(lastPrompt.indexOf("Ativo PETR4"));
        CitedAssetDTO petr4 = cited.get(1);
        assertThat(petr4.name()).isEqualTo("Petroleo Brasileiro SA");
        assertThat(petr4.type()).isEqualTo(MarketAssetType.STOCK);
        assertThat(petr4.sector()).isNull();
        assertThat(petr4.price()).isEqualByComparingTo("41.14");
        assertThat(petr4.changePercent()).isEqualByComparingTo("0.24");
        assertThat(petr4.consultedAt()).isEqualTo(NOW);
        assertThat(petr4.priceOutdated()).isFalse();
        assertThat(petr4.source()).isEqualTo("brapi.dev");
    }

    @Test
    void chat_readyHistory_returnsTheSummary() {
        when(history.history("PETR4")).thenReturn(new AssetHistoryDTO("PETR4", AssetHistoryDTO.Status.READY, List.of(
                new AssetHistoryDTO.Point(LocalDate.of(2026, 9, 30), new BigDecimal("50.00")),
                new AssetHistoryDTO.Point(LocalDate.of(2026, 12, 28), new BigDecimal("40.00"))), null, "brapi.dev"));

        MentionedAssetsDTO.History summary = investments.chat("como está a petrobras", user).assets().getFirst().history();

        assertThat(summary.status()).isEqualTo(AssetHistoryDTO.Status.READY);
        assertThat(summary.first().date()).isEqualTo(LocalDate.of(2026, 9, 30));
        assertThat(summary.last().close()).isEqualByComparingTo("40.00");
        assertThat(summary.periodChange()).isEqualByComparingTo("-20.00");
        assertThat(summary.monthChange()).isEqualByComparingTo("-20.00");
        assertThat(summary.min().close()).isEqualByComparingTo("40.00");
        assertThat(summary.max().close()).isEqualByComparingTo("50.00");
    }

    @Test
    void chat_moreThanThreeAssets_returnsOnlyThree() {
        for (String code : List.of("PETR3", "PETR4", "VALE3", "ITUB4")) {
            when(assets.findByCodeAndActiveTrue(code)).thenReturn(Optional.of(stock(code, "10.00", "0.10")));
            when(history.history(code)).thenReturn(new AssetHistoryDTO(code, AssetHistoryDTO.Status.PENDING, List.of(),
                    null, "brapi.dev"));
        }

        assertThat(investments.chat("PETR3, PETR4, VALE3 e ITUB4", user).assets()).extracting(CitedAssetDTO::code)
                .containsExactly("PETR3", "PETR4", "VALE3");
    }

    @Test
    void chat_noAssetCitedOrFollowUp_hasNoAssets() {
        assertThat(investments.chat("o que é CDB?", user).assets()).isEmpty();
        investments.chat("como está a petrobras", user);

        InvestmentChatResponseDTO followUp = investments.chat("e nos últimos 3 meses?", user);

        assertThat(lastPrompt).contains("Citado em pergunta anterior", "Ativo PETR4");
        assertThat(followUp.assets()).isEmpty();
    }

    @Test
    void chat_codeOutsideCatalog_isLeftOut() {
        when(assets.findByCodeAndActiveTrue("PETR4")).thenReturn(Optional.of(stock("PETR4", "41.14", "0.24")));

        assertThat(investments.chat("compare PETR4 e ABCD3", user).assets()).extracting(CitedAssetDTO::code)
                .containsExactly("PETR4");
        assertThat(investments.chat("e ABCD3?", user).assets()).isEmpty();
    }

    @Test
    void chat_historyPending_returnsPriceAndStatusWithNullNumbers() {
        CitedAssetDTO petr4 = investments.chat("como está a petrobras", user).assets().getFirst();

        assertThat(petr4.price()).isEqualByComparingTo("41.14");
        assertThat(petr4.history()).isEqualTo(MentionedAssetsDTO.History.empty(AssetHistoryDTO.Status.PENDING, "brapi.dev"));
    }

    @Test
    void chat_historyReadFails_returnsPriceWithUnavailableHistory() {
        when(history.history("PETR4")).thenThrow(new IllegalStateException("banco"));

        CitedAssetDTO petr4 = investments.chat("como está a petrobras", user).assets().getFirst();

        assertThat(petr4.price()).isEqualByComparingTo("41.14");
        assertThat(petr4.history())
                .isEqualTo(MentionedAssetsDTO.History.empty(AssetHistoryDTO.Status.UNAVAILABLE, "brapi.dev"));
    }

    @Test
    void chat_marketReadFailsForCitedAsset_answersWithoutAssets() {
        when(assets.findByCodeStartingWithAndTypeAndActiveTrue(anyString(), any())).thenThrow(new IllegalStateException("banco"));

        InvestmentChatResponseDTO response = investments.chat("como está a petrobras", user);

        assertThat(response.reply()).isEqualTo("resposta");
        assertThat(response.assets()).isEmpty();
    }

    @Test
    void chat_replacedReply_keepsTheSameAssets() {
        List<CitedAssetDTO> kept = investments.chat("como está a petrobras", user).assets();
        modelReply = "A Petrobras é uma ótima escolha";

        InvestmentChatResponseDTO replaced = investments.chat("devo comprar petrobras?", user);

        assertThat(replaced.reply()).contains("Não indico investimentos");
        assertThat(replaced.assets()).isNotEmpty().isEqualTo(kept);
    }
}
