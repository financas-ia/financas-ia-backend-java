package com.example.financas.config.jwt;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.exceptions.JWTCreationException;
import com.auth0.jwt.exceptions.JWTVerificationException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

@Service
public class AcessTokenJwt {

    private final String secret;
    private final Duration ttl;
    private final Clock clock;

    public AcessTokenJwt(@Value("${api.security.token.secret}") String secret,
                         @Value("${api.security.token.ttl:PT10M}") Duration ttl,
                         Clock clock) {
        this.secret = secret;
        this.ttl = ttl;
        this.clock = clock;
    }

    public String generateToken(String email) {
        try {
            Algorithm algorithm = Algorithm.HMAC256(secret);
            Instant now = Instant.now(clock);
            return JWT.create()
                    .withIssuer("financas-api")
                    .withSubject(email)
                    .withIssuedAt(now)
                    .withExpiresAt(now.plus(ttl))
                    .withJWTId(UUID.randomUUID().toString())
                    .sign(algorithm);
        } catch (JWTCreationException exception) {
            throw new RuntimeException("Error generating token", exception);
        }
    }

    public String validadeToken (String token) {
        try {
            Algorithm algorithm = Algorithm.HMAC256(secret);
            return JwtVerifiers.build(algorithm, clock)
                    .verify(token)
                    .getSubject();
        } catch (JWTVerificationException exception) {
            return null;
        }
    }
}
