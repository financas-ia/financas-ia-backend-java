package com.example.financas.ia.service;

import com.example.financas.ia.config.AiProperties;
import com.example.financas.ia.domain.Ia;
import com.example.financas.ia.domain.IaSource;
import com.example.financas.ia.domain.dto.InsightResponseDTO;
import com.example.financas.ia.repository.IaRepository;
import com.example.financas.pluggy.repository.TransactionsRepository;
import com.example.financas.shared.exception.ConflictException;
import com.example.financas.shared.exception.TooManyRequestsException;
import com.example.financas.user.repository.UserRepository;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Insight mensal de IA (1 por usuario por mes, unicidade no banco). Nao e transacional: o contexto e a
 * checagem sao lidos em transacao curta, o Gemini e chamado fora de transacao (outra thread, via
 * {@link AiCallExecutor}) e a gravacao usa outra transacao curta.
 *
 * <p>O cliente do Gemini e criado a partir do {@code ChatClient.Builder} sem o advisor de memoria: o insight
 * nunca entra na memoria da conversa do chat.
 *
 * <p>Limite sob demanda: conta linhas {@code ON_DEMAND} criadas no mes corrente de calendario (por
 * {@code createdAt}, fuso America/Sao_Paulo). Como o insight gerado e sempre o do mes anterior fechado e a
 * unicidade e por usuario+mes, na pratica cabe uma geracao por mes de referencia; o limite
 * ({@code financas.ai.insights.on-demand-max-per-month}) e checado antes da existencia, para que valores
 * baixos (0 desliga, 1) tenham efeito.
 */
@Service
public class InsightService {

    static final String NO_DATA_MESSAGE = "Sem dados suficientes para gerar o insight do mês";
    private static final ZoneId SAO_PAULO = ZoneId.of("America/Sao_Paulo");
    private static final DateTimeFormatter MONTH_YEAR_FORMAT = DateTimeFormatter.ofPattern("MM/yyyy");
    private static final int MAX_OUTPUT_TOKENS = 1500;

    private final ChatClient chatClient;
    private final AiProperties properties;
    private final AiCallExecutor callExecutor;
    private final FinancialContextBuilder contextBuilder;
    private final ChatPromptFactory promptFactory;
    private final IaRepository iaRepository;
    private final TransactionsRepository transactionsRepository;
    private final UserRepository userRepository;
    private final Clock clock;
    private final TransactionTemplate transactionTemplate;

    public InsightService(ChatClient.Builder chatClientBuilder,
                          AiProperties properties,
                          AiCallExecutor callExecutor,
                          FinancialContextBuilder contextBuilder,
                          ChatPromptFactory promptFactory,
                          IaRepository iaRepository,
                          TransactionsRepository transactionsRepository,
                          UserRepository userRepository,
                          Clock clock,
                          PlatformTransactionManager transactionManager) {
        this.chatClient = chatClientBuilder.build();
        this.properties = properties;
        this.callExecutor = callExecutor;
        this.contextBuilder = contextBuilder;
        this.promptFactory = promptFactory;
        this.iaRepository = iaRepository;
        this.transactionsRepository = transactionsRepository;
        this.userRepository = userRepository;
        this.clock = clock;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    /** Mes anterior fechado (referencia do insight), em America/Sao_Paulo. */
    public YearMonth previousMonth() {
        return YearMonth.now(this.clock.withZone(SAO_PAULO)).minusMonths(1);
    }

    @Transactional(readOnly = true)
    public Page<InsightResponseDTO> list(UUID userId, Pageable pageable) {
        return this.iaRepository.findByUserId(userId, pageable).map(InsightResponseDTO::new);
    }

    /**
     * Geracao sob demanda do insight do mes anterior. 429 se estourou o limite do mes corrente, 409 se o mes ja
     * tem insight ou nao ha transacoes, 503 se o Gemini falhar.
     */
    public InsightResponseDTO generateOnDemand(UUID userId) {
        YearMonth month = this.previousMonth();
        String monthYear = month.format(MONTH_YEAR_FORMAT);
        int max = this.properties.insights().onDemandMaxPerMonth();

        YearMonth current = YearMonth.now(this.clock.withZone(SAO_PAULO));
        Instant from = current.atDay(1).atStartOfDay(SAO_PAULO).toInstant();
        Instant to = current.plusMonths(1).atDay(1).atStartOfDay(SAO_PAULO).toInstant();

        boolean[] checks = this.transactionTemplate.execute(status -> new boolean[]{
                this.iaRepository.countByUserIdAndSourceAndCreatedAtGreaterThanEqualAndCreatedAtLessThan(
                        userId, IaSource.ON_DEMAND, from, to) >= max,
                this.iaRepository.existsByUserIdAndMonthYear(userId, monthYear),
                this.hasTransactions(userId, month)});
        if (checks[0]) {
            long retry = Math.max(1, Duration.between(this.clock.instant(), to).toSeconds());
            throw new TooManyRequestsException("Limite de insights sob demanda do mês excedido", retry);
        }
        if (checks[1]) {
            throw new ConflictException("O insight de " + monthYear + " já existe");
        }
        if (!checks[2]) {
            throw new ConflictException(NO_DATA_MESSAGE);
        }
        return this.generateForUser(userId, month, IaSource.ON_DEMAND)
                .orElseThrow(() -> new ConflictException("O insight de " + monthYear + " já existe"));
    }

    /**
     * Gera e grava o insight do mes. Vazio se o mes ja tem insight (sem chamar o Gemini), se nao ha transacoes
     * no mes ou se outra geracao gravou antes (corrida; a unicidade do banco decide). Falha do Gemini lanca
     * {@link com.example.financas.shared.exception.ServiceUnavailableException} e nada e gravado.
     */
    public Optional<InsightResponseDTO> generateForUser(UUID userId, YearMonth month, IaSource source) {
        String monthYear = month.format(MONTH_YEAR_FORMAT);

        String context = this.transactionTemplate.execute(status -> {
            if (this.iaRepository.existsByUserIdAndMonthYear(userId, monthYear) || !this.hasTransactions(userId, month)) {
                return null;
            }
            return this.contextBuilder.build(userId, month);
        });
        if (context == null) {
            return Optional.empty();
        }

        Prompt prompt = new Prompt(
                List.of(new SystemMessage(this.promptFactory.insightPrompt(context, monthYear)),
                        new UserMessage("Gere o insight do mês " + monthYear + ".")),
                ChatOptions.builder().maxTokens(MAX_OUTPUT_TOKENS).build());
        // outra thread, sem transacao: so o ChatClient (sem memoria) aqui dentro
        String text = this.callExecutor.call("insight", () -> {
            String reply = this.chatClient.prompt(prompt).call().content();
            return reply == null || reply.isBlank() ? null : reply.trim();
        });

        try {
            return Optional.of(this.transactionTemplate.execute(status -> {
                Ia ia = new Ia();
                ia.setUser(this.userRepository.getReferenceById(userId));
                ia.setMonthYear(monthYear);
                ia.setInsight(text);
                ia.setSource(source);
                return new InsightResponseDTO(this.iaRepository.saveAndFlush(ia));
            }));
        } catch (DataIntegrityViolationException ex) {
            // corrida: outra geracao gravou o mesmo user+mes
            return Optional.empty();
        }
    }

    private boolean hasTransactions(UUID userId, YearMonth month) {
        return this.transactionsRepository.existsByUserAndPeriod(userId,
                month.atDay(1).atStartOfDay(SAO_PAULO).toOffsetDateTime(),
                month.plusMonths(1).atDay(1).atStartOfDay(SAO_PAULO).toOffsetDateTime());
    }
}
