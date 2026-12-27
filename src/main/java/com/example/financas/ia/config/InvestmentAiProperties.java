package com.example.financas.ia.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/** Configuracao do agente de investimentos (prefixo {@code financas.ai.investment}); os padroes valem se a propriedade faltar. */
@ConfigurationProperties("financas.ai.investment")
public record InvestmentAiProperties(@DefaultValue Chat chat, @DefaultValue Analysis analysis) {

    public record Chat(
            @DefaultValue("1000") int maxInputChars,
            @DefaultValue("800") int maxOutputTokens,
            AiProperties.RateLimit rateLimit) {
        public Chat {
            rateLimit = rateLimit == null ? new AiProperties.RateLimit(20, Duration.ofHours(1)) : rateLimit;
        }

        public AiProperties.Chat limits() {
            return new AiProperties.Chat(maxInputChars, maxOutputTokens, rateLimit);
        }
    }

    /** Explicacao da carteira por IA. */
    public record Analysis(AiProperties.RateLimit rateLimit) {
        public Analysis {
            rateLimit = rateLimit == null ? new AiProperties.RateLimit(10, Duration.ofDays(1)) : rateLimit;
        }
    }
}
