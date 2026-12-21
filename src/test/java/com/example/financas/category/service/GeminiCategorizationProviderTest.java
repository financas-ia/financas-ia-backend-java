package com.example.financas.category.service;

import com.example.financas.category.domain.entity.Category;
import com.example.financas.category.domain.entity.CategoryKind;
import com.example.financas.ia.config.AiProperties;
import com.example.financas.ia.service.AiCallExecutor;
import com.example.financas.pluggy.domain.entity.TransactionType;
import com.example.financas.shared.exception.ServiceUnavailableException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.ObjectProvider;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class GeminiCategorizationProviderTest {

    @Mock
    private ObjectProvider<ChatClient.Builder> builderProvider;
    @Mock
    private ChatClient.Builder builder;
    @Mock
    private ChatClient chatClient;
    @Mock
    private ChatClient.ChatClientRequestSpec requestSpec;
    @Mock
    private ChatClient.CallResponseSpec callSpec;
    @Mock
    private CategoryCandidates candidates;

    private GeminiCategorizationProvider provider;
    private final UUID userId = UUID.randomUUID();
    private Category mercado;
    private Category pets;

    @BeforeEach
    void setup() {
        AiProperties props = new AiProperties(Duration.ofSeconds(5), null, null, null);
        provider = new GeminiCategorizationProvider(builderProvider, new AiCallExecutor(props, new io.micrometer.core.instrument.simple.SimpleMeterRegistry()), candidates);
        lenient().when(builderProvider.getObject()).thenReturn(builder);
        lenient().when(builder.build()).thenReturn(chatClient);
        lenient().when(chatClient.prompt()).thenReturn(requestSpec);
        lenient().when(requestSpec.system(anyString())).thenReturn(requestSpec);
        lenient().when(requestSpec.user(anyString())).thenReturn(requestSpec);
        lenient().when(requestSpec.call()).thenReturn(callSpec);
        mercado = category("Mercado");
        pets = category("Pets");
        lenient().when(candidates.list(userId, TransactionType.DEBIT)).thenReturn(List.of(mercado, pets));
    }

    private Category category(String name) {
        Category c = new Category();
        c.setId(UUID.randomUUID());
        c.setName(name);
        c.setKind(CategoryKind.EXPENSE);
        c.setActive(true);
        return c;
    }

    @Test
    void suggest_indiceValido_retornaCategoriaComSourceAi() {
        when(callSpec.entity(GeminiCategorizationProvider.CategoryChoice.class))
                .thenReturn(new GeminiCategorizationProvider.CategoryChoice(2));

        Optional<CategorySuggestion> result = provider.suggest(userId, "racao cachorro", TransactionType.DEBIT);

        assertThat(result).hasValueSatisfying(s -> {
            assertThat(s.categoryId()).isEqualTo(pets.getId());
            assertThat(s.source()).isEqualTo(CategorySuggestion.Source.AI);
        });
    }

    @Test
    void suggest_respostaForaDaLista_descartada() {
        when(callSpec.entity(GeminiCategorizationProvider.CategoryChoice.class))
                .thenReturn(new GeminiCategorizationProvider.CategoryChoice(7));
        assertThat(provider.suggest(userId, "racao", TransactionType.DEBIT)).isEmpty();
    }

    @Test
    void suggest_indiceZeroOuNegativo_semSugestao() {
        when(callSpec.entity(GeminiCategorizationProvider.CategoryChoice.class))
                .thenReturn(new GeminiCategorizationProvider.CategoryChoice(0), new GeminiCategorizationProvider.CategoryChoice(-1));
        assertThat(provider.suggest(userId, "racao", TransactionType.DEBIT)).isEmpty();
        assertThat(provider.suggest(userId, "racao", TransactionType.DEBIT)).isEmpty();
    }

    @Test
    void suggest_promptTemSoDescricaoSanitizadaENomesDeCategorias() {
        when(callSpec.entity(GeminiCategorizationProvider.CategoryChoice.class))
                .thenReturn(new GeminiCategorizationProvider.CategoryChoice(1));

        provider.suggest(userId, "Compra joao.silva@gmail.com 123.456.789-09 (11) 91234-5678 mercado", TransactionType.DEBIT);

        ArgumentCaptor<String> user = ArgumentCaptor.forClass(String.class);
        verify(requestSpec).user(user.capture());
        String prompt = user.getValue();
        assertThat(prompt).contains("compra mercado", "1. Mercado", "2. Pets");
        assertThat(prompt).doesNotContain("joao", "gmail", "@", "123", "91234", userId.toString());
    }

    @Test
    void suggest_pixComNome_enviaSoOPrefixo() {
        when(callSpec.entity(GeminiCategorizationProvider.CategoryChoice.class))
                .thenReturn(new GeminiCategorizationProvider.CategoryChoice(0));

        provider.suggest(userId, "Pix Maria Souza", TransactionType.DEBIT);

        ArgumentCaptor<String> user = ArgumentCaptor.forClass(String.class);
        verify(requestSpec).user(user.capture());
        assertThat(user.getValue()).contains("Descrição: pix\n").doesNotContain("maria", "souza");
    }

    @Test
    void suggest_falhaDoModelo_lancaServiceUnavailable() {
        when(callSpec.entity(GeminiCategorizationProvider.CategoryChoice.class)).thenThrow(new RuntimeException("boom"));
        assertThatThrownBy(() -> provider.suggest(userId, "racao", TransactionType.DEBIT))
                .isInstanceOf(ServiceUnavailableException.class);
    }

    @Test
    void suggest_semBeanDoBuilder_lancaServiceUnavailable() {
        when(builderProvider.getObject()).thenThrow(new org.springframework.beans.factory.NoSuchBeanDefinitionException("ChatClient.Builder"));
        assertThatThrownBy(() -> provider.suggest(userId, "racao", TransactionType.DEBIT))
                .isInstanceOf(ServiceUnavailableException.class);
    }

    @Test
    void suggest_semCategoriasOuDescricaoVazia_naoChamaModelo() {
        when(candidates.list(userId, TransactionType.CREDIT)).thenReturn(List.of());
        assertThat(provider.suggest(userId, "salario", TransactionType.CREDIT)).isEmpty();
        assertThat(provider.suggest(userId, "a@b.com", TransactionType.DEBIT)).isEmpty();
        verify(chatClient, never()).prompt();
    }
}
