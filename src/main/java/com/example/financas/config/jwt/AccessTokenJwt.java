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
public class AccessTokenJwt {

    private final String secret;
    private final Duration ttl;
    private final Clock clock;

    public AccessTokenJwt(@Value("${api.security.token.secret}") String secret,
                         @Value("${api.security.token.ttl:PT10M}") Duration ttl,
                         Clock clock) {
        this.secret = secret;
        this.ttl = ttl;
        this.clock = clock;
    }

    static final String USER_ID_CLAIM = "uid";

    public String generateToken(String email, UUID userId) {
        try {
            Algorithm algorithm = Algorithm.HMAC256(secret);
            Instant now = Instant.now(clock);
            return JWT.create()
                    .withIssuer("financas-api")
                    .withSubject(email)
                    .withClaim(USER_ID_CLAIM, userId.toString())
                    .withIssuedAt(now)
                    .withExpiresAt(now.plus(ttl))
                    .withJWTId(UUID.randomUUID().toString())
                    .sign(algorithm);
        } catch (JWTCreationException exception) {
            throw new RuntimeException("Error generating token", exception);
        }
    }

    /** Valida o token e devolve e-mail (subject) + id (claim uid); null se invalido ou expirado. */
    public TokenIdentity validateIdentity(String token) {
        try {
            Algorithm algorithm = Algorithm.HMAC256(secret);
            var decoded = JwtVerifiers.build(algorithm, clock).verify(token);
            return new TokenIdentity(decoded.getSubject(), TokenIdentity.parseUserId(decoded.getClaim(USER_ID_CLAIM).asString()));
        } catch (JWTVerificationException exception) {
            return null;
        }
    }

    public String validateToken (String token) {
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
