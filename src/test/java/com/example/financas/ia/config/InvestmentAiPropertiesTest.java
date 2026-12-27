package com.example.financas.ia.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

class InvestmentAiPropertiesTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner().withUserConfiguration(AiConfig.class);

    @Test
    void chat_semPropriedades_usaPadroes() {
        runner.run(context -> {
            InvestmentAiProperties.Chat chat = context.getBean(InvestmentAiProperties.class).chat();
            assertThat(chat.maxInputChars()).isEqualTo(1000);
            assertThat(chat.maxOutputTokens()).isEqualTo(800);
            assertThat(chat.rateLimit()).isEqualTo(new AiProperties.RateLimit(20, Duration.ofHours(1)));
        });
    }

    @Test
    void chat_limiteProprio_naoAlteraODoAssistenteDeContas() {
        runner.withPropertyValues("financas.ai.investment.chat.rate-limit.max=5",
                "financas.ai.investment.chat.rate-limit.window=PT10M").run(context -> {
            assertThat(context.getBean(InvestmentAiProperties.class).chat().limits().rateLimit())
                    .isEqualTo(new AiProperties.RateLimit(5, Duration.ofMinutes(10)));
            assertThat(context.getBean(AiProperties.class).chat().rateLimit().max()).isEqualTo(30);
        });
    }
}
