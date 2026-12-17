package com.example.financas.config.jwt;

import com.auth0.jwt.JWT;
import com.auth0.jwt.JWTVerifier;
import com.auth0.jwt.algorithms.Algorithm;

import java.time.Clock;

final class JwtVerifiers {

    private JwtVerifiers() {
    }

    /** Verificador que usa o Clock injetado para checar expiracao (e nao o relogio do sistema). */
    static JWTVerifier build(Algorithm algorithm, Clock clock) {
        var verification = (JWTVerifier.BaseVerification) JWT.require(algorithm).withIssuer("financas-api");
        return verification.build(clock);
    }
}
