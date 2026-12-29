package com.example.financas.ia.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/** Configuracao compartilhada de IA (prefixo {@code financas.ai}); os padroes valem se a propriedade faltar. */
@ConfigurationProperties("financas.ai")
public record AiProperties(
        @DefaultValue("PT20S") Duration timeout,
        @DefaultValue Chat chat,
        @DefaultValue Insights insights,
        @DefaultValue Categorization categorization) {

    public record Chat(
            @DefaultValue("1000") int maxInputChars,
            @DefaultValue("800") int maxOutputTokens,
            RateLimit rateLimit) {
        public Chat {
            rateLimit = rateLimit == null ? new RateLimit(30, Duration.ofHours(1)) : rateLimit;
        }
    }

    public record Insights(@DefaultValue("2") int onDemandMaxPerMonth) {
    }

    public record Categorization(
            @DefaultValue("P30D") Duration cacheTtl,
            RateLimit rateLimit,
            RateLimit batchRateLimit) {
        public Categorization {
            rateLimit = rateLimit == null ? new RateLimit(60, Duration.ofHours(1)) : rateLimit;
            batchRateLimit = batchRateLimit == null ? new RateLimit(20, Duration.ofHours(1)) : batchRateLimit;
        }
    }

    public record RateLimit(int max, Duration window) {
    }
}
