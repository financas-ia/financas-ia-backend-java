package com.example.financas.ia.ratelimit;

import com.example.financas.shared.exception.ServiceUnavailableException;
import com.example.financas.shared.exception.TooManyRequestsException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * Limite de uso de IA por usuario: contador no Redis (chave {@code ai:rl:<bucket>:<userId>}, janela fixa).
 * Redis indisponivel falha fechado (503), pois o chat tambem depende dele.
 */
@Component
public class AiRateLimiter {

    private static final Logger log = LoggerFactory.getLogger(AiRateLimiter.class);

    static final String LIMIT_MESSAGE = "Limite de uso do assistente atingido; tente novamente mais tarde";
    static final String UNAVAILABLE_MESSAGE = "Assistente indisponível no momento";

    private final StringRedisTemplate redis;

    public AiRateLimiter(StringRedisTemplate redis) {
        this.redis = redis;
    }

    public void check(UUID userId, String bucket, int max, Duration window) {
        String key = "ai:rl:" + bucket + ":" + userId;
        long count;
        long ttl;
        try {
            Long incremented = redis.opsForValue().increment(key);
            count = incremented == null ? 1 : incremented;
            if (count == 1) {
                redis.expire(key, window);
            }
            Long remaining = redis.getExpire(key, TimeUnit.SECONDS);
            if (remaining == null || remaining < 0) {
                // chave sem TTL (falha entre INCR e EXPIRE): reaplica para nao bloquear para sempre
                redis.expire(key, window);
                remaining = window.toSeconds();
            }
            ttl = remaining;
        } catch (DataAccessException ex) {
            log.error("AI rate limiter unavailable: {}", ex.getClass().getSimpleName());
            throw new ServiceUnavailableException(UNAVAILABLE_MESSAGE, ex);
        }
        if (count > max) {
            throw new TooManyRequestsException(LIMIT_MESSAGE, Math.max(1, ttl));
        }
    }
}
