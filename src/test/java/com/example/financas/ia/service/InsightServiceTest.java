package com.example.financas.ia.service;

import com.example.financas.ia.config.AiProperties;
import com.example.financas.ia.domain.Ia;
import com.example.financas.ia.domain.IaSource;
import com.example.financas.ia.domain.dto.InsightResponseDTO;
import com.example.financas.ia.repository.IaRepository;
import com.example.financas.pluggy.repository.TransactionsRepository;
import com.example.financas.shared.exception.ConflictException;
import com.example.financas.shared.exception.ServiceUnavailableException;
import com.example.financas.shared.exception.TooManyRequestsException;
import com.example.financas.user.domain.entity.User;
import com.example.financas.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class InsightServiceTest {

    private static final YearMonth NOVEMBER = YearMonth.of(2026, 11);

    private ChatClient chatClient;
    private ChatClient.ChatClientRequestSpec requestSpec;
    private ChatClient.CallResponseSpec callSpec;
    private FinancialContextBuilder contextBuilder;
    private IaRepository iaRepository;
    private TransactionsRepository transactionsRepository;
    private UserRepository userRepository;
    private InsightService service;
    private final UUID userId = UUID.randomUUID();

    @BeforeEach
    void setup() {
        chatClient = mock(ChatClient.class);
        requestSpec = mock(ChatClient.ChatClientRequestSpec.class);
        callSpec = mock(ChatClient.CallResponseSpec.class);
        when(chatClient.prompt(any(Prompt.class))).thenReturn(requestSpec);
        when(requestSpec.call()).thenReturn(callSpec);
        ChatClient.Builder builder = mock(ChatClient.Builder.class);
        when(builder.build()).thenReturn(chatClient);
        contextBuilder = mock(FinancialContextBuilder.class);
        iaRepository = mock(IaRepository.class);
        transactionsRepository = mock(TransactionsRepository.class);
        userRepository = mock(UserRepository.class);
        AiProperties props = new AiProperties(Duration.ofSeconds(2), null, new AiProperties.Insights(2), null);
        // 2026-12-15 em Sao Paulo: mes anterior = 11/2026
        Clock clock = Clock.fixed(Instant.parse("2026-12-15T12:00:00Z"), ZoneId.of("UTC"));
        service = new InsightService(builder, props, new AiCallExecutor(props, new io.micrometer.core.instrument.simple.SimpleMeterRegistry()), contextBuilder, new ChatPromptFactory(),
                iaRepository, transactionsRepository, userRepository, clock, mock(PlatformTransactionManager.class));

        when(transactionsRepository.existsByUserAndPeriod(eq(userId), any(), any())).thenReturn(true);
        when(contextBuilder.build(userId, NOVEMBER)).thenReturn("Mês de referência: 11/2026");
        when(userRepository.getReferenceById(userId)).thenReturn(new User());
        when(iaRepository.saveAndFlush(any(Ia.class))).thenAnswer(i -> {
            Ia ia = i.getArgument(0);
            ia.setId(UUID.randomUUID());
            return ia;
        });
    }

    @Test
    void generateForUser_noInsightYet_savesWithMonthAndSource() {
        when(callSpec.content()).thenReturn("  Texto do insight  ");

        Optional<InsightResponseDTO> result = service.generateForUser(userId, NOVEMBER, IaSource.SCHEDULED);

        assertTrue(result.isPresent());
        ArgumentCaptor<Ia> saved = ArgumentCaptor.forClass(Ia.class);
        verify(iaRepository).saveAndFlush(saved.capture());
        assertEquals("11/2026", saved.getValue().getMonthYear());
        assertEquals("Texto do insight", saved.getValue().getInsight());
        assertEquals(IaSource.SCHEDULED, saved.getValue().getSource());
        assertEquals("11/2026", result.get().monthYear());
    }

    @Test
    void generateForUser_longText_isPersistedWithoutTruncation() {
        String longText = "a".repeat(8000);
        when(callSpec.content()).thenReturn(longText);

        service.generateForUser(userId, NOVEMBER, IaSource.SCHEDULED);

        ArgumentCaptor<Ia> saved = ArgumentCaptor.forClass(Ia.class);
        verify(iaRepository).saveAndFlush(saved.capture());
        assertEquals(8000, saved.getValue().getInsight().length());
    }

    @Test
    void generateForUser_promptHasContextAndNoPii() {
        when(callSpec.content()).thenReturn("ok");

        service.generateForUser(userId, NOVEMBER, IaSource.SCHEDULED);

        ArgumentCaptor<Prompt> prompt = ArgumentCaptor.forClass(Prompt.class);
        verify(chatClient).prompt(prompt.capture());
        StringBuilder all = new StringBuilder();
        for (Message m : prompt.getValue().getInstructions()) {
            all.append(m.getText());
        }
        assertTrue(all.toString().contains(ChatPromptFactory.CONTEXT_START + "\nMês de referência: 11/2026\n"));
        assertFalse(all.toString().contains(userId.toString()));
    }

    @Test
    void generateForUser_monthAlreadyExists_doesNotCallGemini() {
        when(iaRepository.existsByUserIdAndMonthYear(userId, "11/2026")).thenReturn(true);

        assertTrue(service.generateForUser(userId, NOVEMBER, IaSource.SCHEDULED).isEmpty());

        verifyNoInteractions(chatClient);
        verify(iaRepository, never()).saveAndFlush(any());
    }

    @Test
    void generateForUser_noTransactions_doesNotCallGemini() {
        when(transactionsRepository.existsByUserAndPeriod(eq(userId), any(), any())).thenReturn(false);

        assertTrue(service.generateForUser(userId, NOVEMBER, IaSource.SCHEDULED).isEmpty());

        verifyNoInteractions(chatClient);
        verify(iaRepository, never()).saveAndFlush(any());
    }

    @Test
    void generateForUser_geminiFails_throws503AndSavesNothing() {
        when(callSpec.content()).thenThrow(new RuntimeException("boom"));

        assertThrows(ServiceUnavailableException.class,
                () -> service.generateForUser(userId, NOVEMBER, IaSource.SCHEDULED));

        verify(iaRepository, never()).saveAndFlush(any());
    }

    @Test
    void generateForUser_blankReply_throws503() {
        when(callSpec.content()).thenReturn("  ");

        assertThrows(ServiceUnavailableException.class,
                () -> service.generateForUser(userId, NOVEMBER, IaSource.SCHEDULED));
    }

    @Test
    void generateForUser_uniqueViolationOnSave_returnsEmpty() {
        when(callSpec.content()).thenReturn("ok");
        when(iaRepository.saveAndFlush(any(Ia.class))).thenThrow(new DataIntegrityViolationException("uk"));

        assertTrue(service.generateForUser(userId, NOVEMBER, IaSource.SCHEDULED).isEmpty());
    }

    @Test
    void generateOnDemand_available_savesOnDemandForPreviousMonth() {
        when(callSpec.content()).thenReturn("ok");

        InsightResponseDTO dto = service.generateOnDemand(userId);

        assertEquals("11/2026", dto.monthYear());
        assertEquals(IaSource.ON_DEMAND, dto.source());
    }

    @Test
    void generateOnDemand_monthAlreadyExists_throws409WithoutGemini() {
        when(iaRepository.existsByUserIdAndMonthYear(userId, "11/2026")).thenReturn(true);

        assertThrows(ConflictException.class, () -> service.generateOnDemand(userId));

        verifyNoInteractions(chatClient);
    }

    @Test
    void generateOnDemand_noTransactions_throws409InsufficientData() {
        when(transactionsRepository.existsByUserAndPeriod(eq(userId), any(), any())).thenReturn(false);

        ConflictException ex = assertThrows(ConflictException.class, () -> service.generateOnDemand(userId));

        assertTrue(ex.getMessage().toLowerCase().contains("sem dados suficientes"));
        verifyNoInteractions(chatClient);
    }

    @Test
    void generateOnDemand_limitExceeded_throws429WithRetryAfter() {
        when(iaRepository.countByUserIdAndSourceAndCreatedAtGreaterThanEqualAndCreatedAtLessThan(
                eq(userId), eq(IaSource.ON_DEMAND), any(), any())).thenReturn(2L);

        TooManyRequestsException ex = assertThrows(TooManyRequestsException.class, () -> service.generateOnDemand(userId));

        // de 15/12 12:00Z ate 01/01 03:00Z (meia-noite em Sao Paulo)
        assertEquals(Duration.between(Instant.parse("2026-12-15T12:00:00Z"), Instant.parse("2027-01-01T03:00:00Z")).toSeconds(),
                ex.getRetryAfterSeconds());
        verifyNoInteractions(chatClient);
    }

    @Test
    void generateOnDemand_countsOnlyCurrentCalendarMonth() {
        when(callSpec.content()).thenReturn("ok");

        service.generateOnDemand(userId);

        ArgumentCaptor<Instant> from = ArgumentCaptor.forClass(Instant.class);
        ArgumentCaptor<Instant> to = ArgumentCaptor.forClass(Instant.class);
        verify(iaRepository).countByUserIdAndSourceAndCreatedAtGreaterThanEqualAndCreatedAtLessThan(
                eq(userId), eq(IaSource.ON_DEMAND), from.capture(), to.capture());
        assertEquals(Instant.parse("2026-12-01T03:00:00Z"), from.getValue());
        assertEquals(Instant.parse("2027-01-01T03:00:00Z"), to.getValue());
    }

    @Test
    void generateOnDemand_raceOnSave_throws409() {
        when(callSpec.content()).thenReturn("ok");
        when(iaRepository.saveAndFlush(any(Ia.class))).thenThrow(new DataIntegrityViolationException("uk"));

        assertThrows(ConflictException.class, () -> service.generateOnDemand(userId));
    }

    @Test
    void generateOnDemand_geminiFails_throws503() {
        when(callSpec.content()).thenThrow(new RuntimeException("boom"));

        assertThrows(ServiceUnavailableException.class, () -> service.generateOnDemand(userId));
        verify(iaRepository, never()).saveAndFlush(any());
    }

    @Test
    void previousMonth_usesSaoPauloClock() {
        assertEquals(NOVEMBER, service.previousMonth());
    }
}
