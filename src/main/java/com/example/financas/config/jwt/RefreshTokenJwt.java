package com.example.financas.config.jwt;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.exceptions.JWTCreationException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

@Service
public class RefreshTokenJwt {

    private final String secret;
    private final Duration ttl;
    private final Clock clock;

    public RefreshTokenJwt(@Value("${api.security.refresh-token.secret}") String secret,
                           @Value("${api.security.refresh-token.ttl:P7D}") Duration ttl,
                           Clock clock) {
        this.secret = secret;
        this.ttl = ttl;
        this.clock = clock;
    }

    public String generateToken(String email) {
        return generateToken(email, null);
    }

    /** Gera o token da sessao (familia {@code fid}); o claim {@code jti} e unico por token. */
    public String generateToken(String email, UUID familyId) {
        try {
            Algorithm algorithm = Algorithm.HMAC256(secret);
            Instant now = Instant.now(clock);
            return JWT.create()
                    .withIssuer("financas-api")
                    .withSubject(email)
                    .withIssuedAt(now)
                    .withExpiresAt(now.plus(ttl))
                    .withJWTId(UUID.randomUUID().toString())
                    .withClaim("fid", familyId == null ? null : familyId.toString())
                    .sign(algorithm);
        } catch (JWTCreationException exception) {
            throw new RuntimeException("Error generating refresh token", exception);
        }
    }

    /** Expiracao de um token que a propria API acabou de gerar (so decodifica, nao valida assinatura). */
    public Instant expiresAt(String token) {
        return JWT.decode(token).getExpiresAtAsInstant();
    }

    public String validadeToken(String token) {
        try {
            Algorithm algorithm = Algorithm.HMAC256(secret);
            return JwtVerifiers.build(algorithm, clock)
                    .verify(token)
                    .getSubject();
        } catch (Exception exception) {
            return null;
        }
    }
}
