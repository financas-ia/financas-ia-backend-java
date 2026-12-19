package com.example.financas.config.jwt;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.exceptions.IncorrectClaimException;
import com.auth0.jwt.exceptions.SignatureVerificationException;
import com.auth0.jwt.exceptions.TokenExpiredException;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class JwtVerifiersTest {

    private static final Instant NOW = Instant.parse("2026-12-19T12:00:00Z");
    private static final Algorithm ALGORITHM = Algorithm.HMAC256("test-secret-with-more-than-32-characters-xxxx");

    private String token(String issuer, Instant expiresAt, Algorithm algorithm) {
        return token(issuer, NOW.minusSeconds(60), expiresAt, algorithm);
    }

    private String token(String issuer, Instant issuedAt, Instant expiresAt, Algorithm algorithm) {
        return JWT.create().withIssuer(issuer).withSubject("u@x.com")
                .withIssuedAt(issuedAt).withExpiresAt(expiresAt).sign(algorithm);
    }

    @Test
    void build_validToken_returnsSubject() {
        String token = token("financas-api", NOW.plusSeconds(60), ALGORITHM);

        assertEquals("u@x.com", JwtVerifiers.build(ALGORITHM, Clock.fixed(NOW, ZoneOffset.UTC)).verify(token).getSubject());
    }

    @Test
    void build_usesInjectedClockForExpiration() {
        String token = token("financas-api", NOW.plusSeconds(60), ALGORITHM);
        Clock later = Clock.fixed(NOW.plusSeconds(3600), ZoneOffset.UTC);

        assertThrows(TokenExpiredException.class, () -> JwtVerifiers.build(ALGORITHM, later).verify(token));
    }

    @Test
    void build_tokenExpiredForSystemClockButValidForInjectedClock_isAccepted() {
        Instant past = Instant.parse("2020-01-01T00:00:00Z");
        String token = token("financas-api", past.minusSeconds(60), past.plusSeconds(60), ALGORITHM);

        assertEquals("u@x.com",
                JwtVerifiers.build(ALGORITHM, Clock.fixed(past, ZoneOffset.UTC)).verify(token).getSubject());
    }

    @Test
    void build_wrongIssuer_isRejected() {
        String token = token("outro-emissor", NOW.plusSeconds(60), ALGORITHM);

        assertThrows(IncorrectClaimException.class,
                () -> JwtVerifiers.build(ALGORITHM, Clock.fixed(NOW, ZoneOffset.UTC)).verify(token));
    }

    @Test
    void build_wrongSignature_isRejected() {
        String token = token("financas-api", NOW.plusSeconds(60), Algorithm.HMAC256("another-secret-with-more-than-32-characters-xx"));

        assertThrows(SignatureVerificationException.class,
                () -> JwtVerifiers.build(ALGORITHM, Clock.fixed(NOW, ZoneOffset.UTC)).verify(token));
    }
}
