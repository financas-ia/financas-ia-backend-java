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

class PreAuthTokenJwtTest {

    private static final String SECRET = "test-secret-with-more-than-32-characters-xxxx";
    private static final Instant NOW = Instant.parse("2026-01-10T12:00:00Z");

    private PreAuthTokenJwt jwt(Clock clock, Duration ttl) {
        return new PreAuthTokenJwt(SECRET, ttl, clock);
    }

    private Clock fixed(ZoneId zone) {
        return Clock.fixed(NOW, zone);
    }

    @Test
    void generate_fixedClock_expiresAfterDefaultTtlRegardlessOfZone() {
        for (ZoneId zone : new ZoneId[]{ZoneOffset.UTC, ZoneId.of("Asia/Tokyo"), ZoneId.of("America/Sao_Paulo")}) {
            DecodedJWT decoded = JWT.decode(jwt(fixed(zone), Duration.ofMinutes(10)).generatePreAuthToken("a@x.com", java.util.UUID.nameUUIDFromBytes("a@x.com".getBytes())));
            assertEquals(NOW, decoded.getIssuedAtAsInstant());
            assertEquals(NOW.plus(Duration.ofMinutes(10)), decoded.getExpiresAtAsInstant());
        }
    }

    @Test
    void generate_customTtl_expFollowsTtl() {
        DecodedJWT decoded = JWT.decode(jwt(fixed(ZoneOffset.UTC), Duration.ofMinutes(3)).generatePreAuthToken("a@x.com", java.util.UUID.nameUUIDFromBytes("a@x.com".getBytes())));
        assertEquals(NOW.plus(Duration.ofMinutes(3)), decoded.getExpiresAtAsInstant());
    }

    @Test
    void validate_tokenWithinTtl_returnsSubject() {
        PreAuthTokenJwt jwt = jwt(Clock.systemUTC(), Duration.ofMinutes(10));
        assertEquals("a@x.com", jwt.validatePreAuthToken(jwt.generatePreAuthToken("a@x.com", java.util.UUID.nameUUIDFromBytes("a@x.com".getBytes()))));
    }

    @Test
    void validateIdentity_validToken_returnsEmailAndUserId() {
        PreAuthTokenJwt jwt = jwt(Clock.systemUTC(), Duration.ofMinutes(10));
        java.util.UUID id = java.util.UUID.randomUUID();

        TokenIdentity identity = jwt.validateIdentity(jwt.generatePreAuthToken("a@x.com", id));

        assertEquals("a@x.com", identity.email());
        assertTrue(identity.matches(id));
    }

    @Test
    void validateIdentity_invalidToken_returnsNull() {
        assertNull(jwt(Clock.systemUTC(), Duration.ofMinutes(10)).validateIdentity("not-a-jwt"));
    }

    @Test
    void validate_tokenGeneratedBeyondTtl_isInvalid() {
        Duration ttl = Duration.ofMinutes(10);
        Clock past = Clock.fixed(Instant.now().minus(ttl).minusSeconds(60), ZoneOffset.UTC);
        String token = jwt(past, ttl).generatePreAuthToken("a@x.com", java.util.UUID.nameUUIDFromBytes("a@x.com".getBytes()));
        assertNull(jwt(Clock.systemUTC(), ttl).validatePreAuthToken(token));
    }

    @Test
    void generate_twoTokensSameEmail_haveDifferentJti() {
        PreAuthTokenJwt jwt = jwt(fixed(ZoneOffset.UTC), Duration.ofMinutes(10));
        String a = JWT.decode(jwt.generatePreAuthToken("a@x.com", java.util.UUID.nameUUIDFromBytes("a@x.com".getBytes()))).getId();
        String b = JWT.decode(jwt.generatePreAuthToken("a@x.com", java.util.UUID.nameUUIDFromBytes("a@x.com".getBytes()))).getId();
        assertNotNull(a);
        assertNotEquals(a, b);
    }

    @Test
    void validate_tokenSignedWithOtherSecret_isInvalid() {
        String token = new PreAuthTokenJwt("outro-segredo-com-mais-de-32-caracteres-1", Duration.ofMinutes(10), Clock.systemUTC()).generatePreAuthToken("a@x.com", java.util.UUID.nameUUIDFromBytes("a@x.com".getBytes()));
        assertNull(jwt(Clock.systemUTC(), Duration.ofMinutes(10)).validatePreAuthToken(token));
    }

    @Test
    void generate_token_hasPreAuthTypeClaim() {
        DecodedJWT decoded = JWT.decode(jwt(fixed(ZoneOffset.UTC), Duration.ofMinutes(10)).generatePreAuthToken("a@x.com", java.util.UUID.nameUUIDFromBytes("a@x.com".getBytes())));
        assertEquals("pre_auth", decoded.getClaim("type").asString());
    }

    @Test
    void validate_tokenWithoutTypeClaim_returnsNull() {
        String token = JWT.create().withIssuer("financas-api").withSubject("a@x.com")
                .withExpiresAt(Instant.now().plusSeconds(300))
                .sign(com.auth0.jwt.algorithms.Algorithm.HMAC256(SECRET));
        assertNull(jwt(Clock.systemUTC(), Duration.ofMinutes(10)).validatePreAuthToken(token));
    }

    @Test
    void validate_garbageToken_returnsNullInsteadOfThrowing() {
        assertNull(jwt(Clock.systemUTC(), Duration.ofMinutes(10)).validatePreAuthToken("not-a-jwt"));
    }
}
