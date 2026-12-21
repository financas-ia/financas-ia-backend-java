package com.example.financas.config.jwt;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.exceptions.JWTCreationException;
import com.auth0.jwt.exceptions.JWTVerificationException;
import com.auth0.jwt.interfaces.DecodedJWT;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

@Service
public class PreAuthTokenJwt {

    static final String TYPE_CLAIM = "type";
    static final String TYPE_PRE_AUTH = "pre_auth";

    private final String preAuthToken;
    private final Duration ttl;
    private final Clock clock;

    public PreAuthTokenJwt(@Value("${api.security.preauth.token}") String preAuthToken,
                           @Value("${api.security.preauth.ttl:PT10M}") Duration ttl,
                           Clock clock) {
        this.preAuthToken = preAuthToken;
        this.ttl = ttl;
        this.clock = clock;
    }

    public String generatePreAuthToken(String email, UUID userId) {
        try {
            Algorithm algorithm = Algorithm.HMAC256(preAuthToken);
            Instant now = Instant.now(clock);
            return JWT.create()
                    .withIssuer("financas-api")
                    .withSubject(email)
                    .withClaim(AccessTokenJwt.USER_ID_CLAIM, userId.toString())
                    .withClaim(TYPE_CLAIM, TYPE_PRE_AUTH)
                    .withIssuedAt(now)
                    .withExpiresAt(now.plus(ttl))
                    .withJWTId(UUID.randomUUID().toString())
                    .sign(algorithm);
        } catch (JWTCreationException exception) {
            throw new RuntimeException("Error generating pre-auth token", exception);
        }
    }

    /** Como {@link #validatePreAuthToken}, mas devolve tambem o id do usuario (claim uid); null se invalido. */
    public TokenIdentity validateIdentity(String token) {
        try {
            Algorithm algorithm = Algorithm.HMAC256(preAuthToken);
            DecodedJWT decoded = JwtVerifiers.build(algorithm, clock).verify(token);
            if (!TYPE_PRE_AUTH.equals(decoded.getClaim(TYPE_CLAIM).asString())) {
                return null;
            }
            return new TokenIdentity(decoded.getSubject(),
                    TokenIdentity.parseUserId(decoded.getClaim(AccessTokenJwt.USER_ID_CLAIM).asString()));
        } catch (JWTVerificationException exception) {
            return null;
        }
    }

    /** Devolve o e-mail do token ou null se for invalido, expirado ou nao for do tipo pre_auth. */
    public String validatePreAuthToken(String token) {
        try {
            Algorithm algorithm = Algorithm.HMAC256(preAuthToken);
            DecodedJWT decoded = JwtVerifiers.build(algorithm, clock).verify(token);
            if (!TYPE_PRE_AUTH.equals(decoded.getClaim(TYPE_CLAIM).asString())) {
                return null;
            }
            return decoded.getSubject();
        } catch (JWTVerificationException exception) {
            return null;
        }
    }
}
