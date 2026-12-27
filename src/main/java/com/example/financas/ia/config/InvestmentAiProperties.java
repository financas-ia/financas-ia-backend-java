package com.example.financas.ia.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/** Configuracao do agente de investimentos (prefixo {@code financas.ai.investment}); os padroes valem se a propriedade faltar. */
@ConfigurationProperties("financas.ai.investment")
public record InvestmentAiProperties(@DefaultValue Chat chat, @DefaultValue Recommendation recommendation) {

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

    /** Desligada por padrao: ligar exige as condicoes de abertura da spec (CVM, Gemini pago, planos da Pluggy e da brapi). */
    public record Recommendation(@DefaultValue("false") boolean enabled, AiProperties.RateLimit rateLimit) {
        public Recommendation {
            rateLimit = rateLimit == null ? new AiProperties.RateLimit(3, Duration.ofDays(1)) : rateLimit;
        }
    }
}
