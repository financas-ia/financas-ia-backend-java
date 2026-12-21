package com.example.financas.config.jwt;

import com.auth0.jwt.JWT;
import com.auth0.jwt.interfaces.DecodedJWT;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.*;

class RefreshTokenJwtTest {

    private static final String SECRET = "test-secret-with-more-than-32-characters-xxxx";
    private static final Instant NOW = Instant.parse("2026-01-10T12:00:00Z");

    private RefreshTokenJwt jwt(Clock clock, Duration ttl) {
        return new RefreshTokenJwt(SECRET, ttl, clock);
    }

    private Clock fixed(ZoneId zone) {
        return Clock.fixed(NOW, zone);
    }

    @Test
    void generate_fixedClock_expiresAfterDefaultTtlRegardlessOfZone() {
        for (ZoneId zone : new ZoneId[]{ZoneOffset.UTC, ZoneId.of("Asia/Tokyo"), ZoneId.of("America/Sao_Paulo")}) {
            DecodedJWT decoded = JWT.decode(jwt(fixed(zone), Duration.ofDays(7)).generateToken("a@x.com"));
            assertEquals(NOW, decoded.getIssuedAtAsInstant());
            assertEquals(NOW.plus(Duration.ofDays(7)), decoded.getExpiresAtAsInstant());
        }
    }

    @Test
    void generate_customTtl_expFollowsTtl() {
        DecodedJWT decoded = JWT.decode(jwt(fixed(ZoneOffset.UTC), Duration.ofMinutes(3)).generateToken("a@x.com"));
        assertEquals(NOW.plus(Duration.ofMinutes(3)), decoded.getExpiresAtAsInstant());
    }

    @Test
    void validate_tokenWithinTtl_returnsSubject() {
        RefreshTokenJwt jwt = jwt(Clock.systemUTC(), Duration.ofDays(7));
        assertEquals("a@x.com", jwt.validateToken(jwt.generateToken("a@x.com")));
    }

    @Test
    void validate_tokenGeneratedBeyondTtl_isInvalid() {
        Duration ttl = Duration.ofDays(7);
        Clock past = Clock.fixed(Instant.now().minus(ttl).minusSeconds(60), ZoneOffset.UTC);
        String token = jwt(past, ttl).generateToken("a@x.com");
        assertNull(jwt(Clock.systemUTC(), ttl).validateToken(token));
    }

    @Test
    void generate_twoTokensSameEmail_haveDifferentJti() {
        RefreshTokenJwt jwt = jwt(fixed(ZoneOffset.UTC), Duration.ofDays(7));
        String a = JWT.decode(jwt.generateToken("a@x.com")).getId();
        String b = JWT.decode(jwt.generateToken("a@x.com")).getId();
        assertNotNull(a);
        assertNotEquals(a, b);
    }

    @Test
    void validate_tokenSignedWithOtherSecret_isInvalid() {
        String token = new RefreshTokenJwt("outro-segredo-com-mais-de-32-caracteres-1", Duration.ofDays(7), Clock.systemUTC()).generateToken("a@x.com");
        assertNull(jwt(Clock.systemUTC(), Duration.ofDays(7)).validateToken(token));
    }
}
