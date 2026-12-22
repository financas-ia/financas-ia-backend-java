package com.example.financas.config.jwt;

import com.auth0.jwt.JWT;
import com.auth0.jwt.interfaces.DecodedJWT;
import com.example.financas.user.domain.enums.RoleUser;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.*;

class AccessTokenJwtTest {

    private static final String SECRET = "test-secret-with-more-than-32-characters-xxxx";
    private static final Instant NOW = Instant.parse("2026-01-10T12:00:00Z");

    private AccessTokenJwt jwt(Clock clock, Duration ttl) {
        return new AccessTokenJwt(SECRET, ttl, clock);
    }

    private Clock fixed(ZoneId zone) {
        return Clock.fixed(NOW, zone);
    }

    @Test
    void generate_fixedClock_expiresAfterDefaultTtlRegardlessOfZone() {
        for (ZoneId zone : new ZoneId[]{ZoneOffset.UTC, ZoneId.of("Asia/Tokyo"), ZoneId.of("America/Sao_Paulo")}) {
            DecodedJWT decoded = JWT.decode(jwt(fixed(zone), Duration.ofMinutes(10)).generateToken("a@x.com", java.util.UUID.nameUUIDFromBytes("a@x.com".getBytes()), RoleUser.USER));
            assertEquals(NOW, decoded.getIssuedAtAsInstant());
            assertEquals(NOW.plus(Duration.ofMinutes(10)), decoded.getExpiresAtAsInstant());
        }
    }

    @Test
    void generate_customTtl_expFollowsTtl() {
        DecodedJWT decoded = JWT.decode(jwt(fixed(ZoneOffset.UTC), Duration.ofMinutes(3)).generateToken("a@x.com", java.util.UUID.nameUUIDFromBytes("a@x.com".getBytes()), RoleUser.USER));
        assertEquals(NOW.plus(Duration.ofMinutes(3)), decoded.getExpiresAtAsInstant());
    }

    @Test
    void validate_tokenWithinTtl_returnsSubject() {
        AccessTokenJwt jwt = jwt(Clock.systemUTC(), Duration.ofMinutes(10));
        assertEquals("a@x.com", jwt.validateToken(jwt.generateToken("a@x.com", java.util.UUID.nameUUIDFromBytes("a@x.com".getBytes()), RoleUser.USER)));
    }

    @Test
    void validateIdentity_validToken_returnsEmailAndUserId() {
        AccessTokenJwt jwt = jwt(Clock.systemUTC(), Duration.ofMinutes(10));
        java.util.UUID id = java.util.UUID.randomUUID();

        TokenIdentity identity = jwt.validateIdentity(jwt.generateToken("a@x.com", id, RoleUser.USER));

        assertEquals("a@x.com", identity.email());
        assertTrue(identity.matches(id));
        assertFalse(identity.matches(java.util.UUID.randomUUID()));
    }

    @Test
    void generate_eachRole_writesRoleClaimWithoutPrefix() {
        AccessTokenJwt jwt = jwt(fixed(ZoneOffset.UTC), Duration.ofMinutes(10));
        for (RoleUser role : RoleUser.values()) {
            DecodedJWT decoded = JWT.decode(jwt.generateToken("a@x.com", java.util.UUID.randomUUID(), role));
            assertEquals(role.name(), decoded.getClaim("role").asString());
        }
    }

    @Test
    void generate_preAuthAndRefreshTokens_haveNoRoleClaim() {
        String preAuth = new PreAuthTokenJwt(SECRET, Duration.ofMinutes(10), Clock.systemUTC())
                .generatePreAuthToken("a@x.com", java.util.UUID.randomUUID());
        String refresh = new RefreshTokenJwt(SECRET, Duration.ofDays(7), Clock.systemUTC())
                .generateToken("a@x.com", java.util.UUID.randomUUID());

        assertTrue(JWT.decode(preAuth).getClaim("role").isMissing());
        assertTrue(JWT.decode(refresh).getClaim("role").isMissing());
    }

    @Test
    void validateIdentity_invalidToken_returnsNull() {
        assertNull(jwt(Clock.systemUTC(), Duration.ofMinutes(10)).validateIdentity("not-a-jwt"));
    }

    @Test
    void validate_tokenGeneratedBeyondTtl_isInvalid() {
        Duration ttl = Duration.ofMinutes(10);
        Clock past = Clock.fixed(Instant.now().minus(ttl).minusSeconds(60), ZoneOffset.UTC);
        String token = jwt(past, ttl).generateToken("a@x.com", java.util.UUID.nameUUIDFromBytes("a@x.com".getBytes()), RoleUser.USER);
        assertNull(jwt(Clock.systemUTC(), ttl).validateToken(token));
    }

    @Test
    void generate_twoTokensSameEmail_haveDifferentJti() {
        AccessTokenJwt jwt = jwt(fixed(ZoneOffset.UTC), Duration.ofMinutes(10));
        String a = JWT.decode(jwt.generateToken("a@x.com", java.util.UUID.nameUUIDFromBytes("a@x.com".getBytes()), RoleUser.USER)).getId();
        String b = JWT.decode(jwt.generateToken("a@x.com", java.util.UUID.nameUUIDFromBytes("a@x.com".getBytes()), RoleUser.USER)).getId();
        assertNotNull(a);
        assertNotEquals(a, b);
    }

    @Test
    void validate_tokenSignedWithOtherSecret_isInvalid() {
        String token = new AccessTokenJwt("outro-segredo-com-mais-de-32-caracteres-1", Duration.ofMinutes(10), Clock.systemUTC()).generateToken("a@x.com", java.util.UUID.nameUUIDFromBytes("a@x.com".getBytes()), RoleUser.USER);
        assertNull(jwt(Clock.systemUTC(), Duration.ofMinutes(10)).validateToken(token));
    }
}
