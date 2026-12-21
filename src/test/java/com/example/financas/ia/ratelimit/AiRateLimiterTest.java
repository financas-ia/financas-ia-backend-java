package com.example.financas.ia.ratelimit;

import com.example.financas.shared.exception.ServiceUnavailableException;
import com.example.financas.shared.exception.TooManyRequestsException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AiRateLimiterTest {

    private static final Duration WINDOW = Duration.ofHours(1);

    @Mock StringRedisTemplate redis;
    @Mock ValueOperations<String, String> ops;

    AiRateLimiter limiter;
    final UUID userId = UUID.randomUUID();

    @BeforeEach
    void setup() {
        when(redis.opsForValue()).thenReturn(ops);
        limiter = new AiRateLimiter(redis);
    }

    @Test
    void check_firstCall_setsExpireAndPasses() {
        String key = "ai:rl:chat:" + userId;
        when(ops.increment(key)).thenReturn(1L);
        when(redis.getExpire(key, TimeUnit.SECONDS)).thenReturn(3600L);

        assertDoesNotThrow(() -> limiter.check(userId, "chat", 3, WINDOW));

        verify(redis).expire(key, WINDOW);
    }

    @Test
    void check_withinLimit_doesNotResetExpire() {
        String key = "ai:rl:chat:" + userId;
        when(ops.increment(key)).thenReturn(3L);
        when(redis.getExpire(key, TimeUnit.SECONDS)).thenReturn(100L);

        assertDoesNotThrow(() -> limiter.check(userId, "chat", 3, WINDOW));

        verify(redis, never()).expire(any(String.class), any(Duration.class));
    }

    @Test
    void check_overLimit_throwsTooManyWithRetryAfter() {
        String key = "ai:rl:chat:" + userId;
        when(ops.increment(key)).thenReturn(4L);
        when(redis.getExpire(key, TimeUnit.SECONDS)).thenReturn(1234L);

        TooManyRequestsException ex = assertThrows(TooManyRequestsException.class,
                () -> limiter.check(userId, "chat", 3, WINDOW));

        assertEquals(1234L, ex.getRetryAfterSeconds());
    }

    @Test
    void check_otherUser_isNotAffected() {
        UUID other = UUID.randomUUID();
        when(ops.increment("ai:rl:chat:" + userId)).thenReturn(10L);
        when(redis.getExpire("ai:rl:chat:" + userId, TimeUnit.SECONDS)).thenReturn(50L);
        when(ops.increment("ai:rl:chat:" + other)).thenReturn(1L);
        when(redis.getExpire("ai:rl:chat:" + other, TimeUnit.SECONDS)).thenReturn(3600L);

        assertThrows(TooManyRequestsException.class, () -> limiter.check(userId, "chat", 3, WINDOW));
        assertDoesNotThrow(() -> limiter.check(other, "chat", 3, WINDOW));
    }

    @Test
    void check_windowExpired_counterRestarts() {
        String key = "ai:rl:chat:" + userId;
        when(ops.increment(key)).thenReturn(4L, 1L); // apos a expiracao o Redis recria a chave em 1
        when(redis.getExpire(key, TimeUnit.SECONDS)).thenReturn(10L, 3600L);

        assertThrows(TooManyRequestsException.class, () -> limiter.check(userId, "chat", 3, WINDOW));
        assertDoesNotThrow(() -> limiter.check(userId, "chat", 3, WINDOW));
    }

    @Test
    void check_keyWithoutTtl_reappliesExpire() {
        String key = "ai:rl:chat:" + userId;
        when(ops.increment(key)).thenReturn(5L);
        when(redis.getExpire(key, TimeUnit.SECONDS)).thenReturn(-1L);

        TooManyRequestsException ex = assertThrows(TooManyRequestsException.class,
                () -> limiter.check(userId, "chat", 3, WINDOW));

        verify(redis).expire(key, WINDOW);
        assertEquals(3600L, ex.getRetryAfterSeconds());
    }

    @Test
    void check_redisDown_failsClosedWith503() {
        when(ops.increment(any(String.class))).thenThrow(new RedisConnectionFailureException("down"));

        assertThrows(ServiceUnavailableException.class, () -> limiter.check(userId, "chat", 3, WINDOW));
    }
}
