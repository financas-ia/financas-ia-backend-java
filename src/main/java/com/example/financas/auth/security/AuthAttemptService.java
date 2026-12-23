package com.example.financas.auth.security;

import com.example.financas.shared.normalization.IdentityNormalizer;
import com.example.financas.config.db.SystemContext;
import com.example.financas.shared.exception.TooManyRequestsException;
import com.github.f4b6a3.uuid.UuidCreator;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

/**
 * Limitador de tentativas de login, 2FA e recuperacao de senha, no PostgreSQL (tabela {@code auth_attempts}).
 * Unico chamador de {@link SystemContext} do limitador (reason {@code auth:rate-limit}).
 * Deve ser chamado FORA de transacao (o controller): cada operacao abre a propria transacao nova,
 * por isso a falha de login continua registrada mesmo quando a transacao do login faz rollback.
 * Chaves guardam so o hash SHA-256 do e-mail normalizado e do IP.
 */
@Service
public class AuthAttemptService {

    static final String REASON = "auth:rate-limit";
    static final String BLOCKED_MESSAGE = "Too many attempts. Try again later";

    private final AuthAttemptRepository repository;
    private final AuthRateLimitProperties props;
    private final Clock clock;
    private final TransactionTemplate tx;

    public AuthAttemptService(AuthAttemptRepository repository, AuthRateLimitProperties props, Clock clock,
                              PlatformTransactionManager transactionManager) {
        this.repository = repository;
        this.props = props;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    // ---- login ----

    /** Lanca 429 se o par e-mail+IP ou o IP estiver bloqueado (mesmo com a senha certa). */
    public void assertLoginAllowed(String email, String ip) {
        assertNotBlocked(
                new Key(AuthAttemptScope.LOGIN_EMAIL_IP, hash(normalize(email) + "|" + ip)),
                new Key(AuthAttemptScope.LOGIN_IP, hash(ip)));
    }

    public void recordLoginFailure(String email, String ip) {
        inTx(() -> {
            registerFailure(AuthAttemptScope.LOGIN_EMAIL_IP, hash(normalize(email) + "|" + ip),
                    props.loginWindow(), props.loginMaxPerEmailIp());
            registerFailure(AuthAttemptScope.LOGIN_IP, hash(ip), props.loginWindow(), props.loginMaxPerIp());
            return null;
        });
    }

    /** Login correto zera so o contador do par e-mail+IP (o do IP continua valendo). */
    public void resetLoginFailures(String email, String ip) {
        inTx(() -> repository.deleteByScopeAndKey(AuthAttemptScope.LOGIN_EMAIL_IP, hash(normalize(email) + "|" + ip)));
    }

    // ---- recuperacao de senha ----

    /** Conta o pedido (o e-mail existindo ou nao) e lanca 429 quando um dos limites ja estava esgotado. */
    public void checkAndRecordRecovery(String email, String ip) {
        assertNotBlocked(
                new Key(AuthAttemptScope.RECOVERY_EMAIL, hash(normalize(email))),
                new Key(AuthAttemptScope.RECOVERY_IP, hash(ip)));
        inTx(() -> {
            registerFailure(AuthAttemptScope.RECOVERY_EMAIL, hash(normalize(email)),
                    props.recoveryWindow(), props.recoveryMaxPerEmail());
            registerFailure(AuthAttemptScope.RECOVERY_IP, hash(ip), props.recoveryWindow(), props.recoveryMaxPerIp());
            return null;
        });
    }

    // ---- reenvio da verificacao de e-mail ----

    /** Mesmos limites da recuperacao de senha, em contadores proprios. */
    public void checkAndRecordVerificationResend(String email, String ip) {
        assertNotBlocked(
                new Key(AuthAttemptScope.VERIFICATION_EMAIL, hash(normalize(email))),
                new Key(AuthAttemptScope.VERIFICATION_IP, hash(ip)));
        inTx(() -> {
            registerFailure(AuthAttemptScope.VERIFICATION_EMAIL, hash(normalize(email)),
                    props.recoveryWindow(), props.recoveryMaxPerEmail());
            registerFailure(AuthAttemptScope.VERIFICATION_IP, hash(ip), props.recoveryWindow(), props.recoveryMaxPerIp());
            return null;
        });
    }

    // ---- cadastro ----

    /**
     * Conta toda tentativa de cadastro do IP, com sucesso ou nao, e lanca 429 acima do limite. Decide pelo
     * contador incrementado (e nao por uma leitura anterior) para que pedidos em paralelo nao passem juntos.
     */
    public void checkAndRecordSignup(String ip) {
        AuthAttempt attempt = inTx(() -> registerFailure(AuthAttemptScope.SIGNUP_IP, hash(ip),
                props.signupWindow(), props.signupMaxPerIp()));
        if (attempt != null && attempt.getFailures() > props.signupMaxPerIp()) {
            Instant until = attempt.getWindowStartedAt().plus(props.signupWindow());
            long seconds = Math.max(1, Duration.between(Instant.now(clock), until).toSeconds());
            throw new TooManyRequestsException(BLOCKED_MESSAGE, seconds);
        }
    }

    // ---- 2FA ----

    /** Lanca 429 se o 2FA do usuario (chave pelo e-mail) esta bloqueado: sem verificar codigo e sem gerar codigo novo. */
    public void assertTwoFactorAllowed(String email) {
        assertNotBlocked(new Key(AuthAttemptScope.TWO_FACTOR, twoFactorKey(email)));
    }

    /**
     * Registra um codigo 2FA errado. O contador e acumulado por usuario na janela (nao reinicia a cada login):
     * {@code block-after} erros bloqueiam o 2FA ate o fim da janela. Devolve o total de erros na janela;
     * o chamador invalida o codigo vigente a cada {@code invalidate-after} erros (ver {@link #shouldInvalidateCode}).
     */
    public int recordTwoFactorFailure(String email) {
        AuthAttempt attempt = inTx(() -> registerFailure(AuthAttemptScope.TWO_FACTOR, twoFactorKey(email),
                props.twoFactorWindow(), props.twoFactorBlockAfter()));
        return attempt == null ? 0 : attempt.getFailures();
    }

    /** A cada {@code invalidate-after} erros acumulados o codigo vigente deve ser invalidado. */
    public boolean shouldInvalidateCode(int totalFailures) {
        return totalFailures > 0 && totalFailures % props.twoFactorInvalidateAfter() == 0;
    }

    private static String twoFactorKey(String email) {
        return hash("2fa:" + normalize(email));
    }

    // ---- senha atual (2FA, troca de senha e de e-mail autenticados) ----

    /** Lanca 429 se o usuario errou a senha atual demais na janela (mesmos limites do login por e-mail+IP, chave so do e-mail). */
    public void assertAccountPasswordAllowed(String email) {
        assertNotBlocked(new Key(AuthAttemptScope.ACCOUNT_PASSWORD, accountPasswordKey(email)));
    }

    public void recordAccountPasswordFailure(String email) {
        inTx(() -> registerFailure(AuthAttemptScope.ACCOUNT_PASSWORD, accountPasswordKey(email),
                props.loginWindow(), props.loginMaxPerEmailIp()));
    }

    public void resetAccountPasswordFailures(String email) {
        inTx(() -> repository.deleteByScopeAndKey(AuthAttemptScope.ACCOUNT_PASSWORD, accountPasswordKey(email)));
    }

    static final int CODE_REQUEST_MAX = 5;

    /** Conta um pedido de codigo por e-mail (enable 2FA, troca de e-mail), bem-sucedido ou nao; 429 quando os 5/hora do usuario ja foram usados. */
    public void checkAndRecordCodeRequest(java.util.UUID userId) {
        Key key = new Key(AuthAttemptScope.ACCOUNT_CODE_REQUEST, hash("code-request:" + userId));
        assertNotBlocked(key);
        inTx(() -> registerFailure(key.scope(), key.keyHash(), props.twoFactorWindow(), CODE_REQUEST_MAX));
    }

    /** Codigo confirmado com sucesso: zera o contador de erros de 2FA do usuario. */
    public void resetTwoFactorFailures(String email) {
        inTx(() -> repository.deleteByScopeAndKey(AuthAttemptScope.TWO_FACTOR, twoFactorKey(email)));
    }

    private static String accountPasswordKey(String email) {
        return hash("pwd:" + normalize(email));
    }

    // ---- limpeza ----

    /** Apaga janelas vencidas ha mais de {@code cleanup-grace} (1 h). Chamado em SystemContext pelo job. */
    public int deleteExpired() {
        Instant now = Instant.now(clock);
        Duration grace = props.cleanupGrace();
        return repository.deleteExpired(List.of(AuthAttemptScope.LOGIN_EMAIL_IP, AuthAttemptScope.LOGIN_IP, AuthAttemptScope.ACCOUNT_PASSWORD),
                        now.minus(props.loginWindow()).minus(grace))
                + repository.deleteExpired(List.of(AuthAttemptScope.RECOVERY_EMAIL, AuthAttemptScope.RECOVERY_IP,
                                AuthAttemptScope.VERIFICATION_EMAIL, AuthAttemptScope.VERIFICATION_IP),
                        now.minus(props.recoveryWindow()).minus(grace))
                + repository.deleteExpired(List.of(AuthAttemptScope.SIGNUP_IP),
                        now.minus(props.signupWindow()).minus(grace))
                + repository.deleteExpired(List.of(AuthAttemptScope.TWO_FACTOR, AuthAttemptScope.ACCOUNT_CODE_REQUEST),
                        now.minus(props.twoFactorWindow()).minus(grace));
    }

    // ---- internos ----

    private record Key(AuthAttemptScope scope, String keyHash) {
    }

    private void assertNotBlocked(Key... keys) {
        Instant now = Instant.now(clock);
        Instant blockedUntil = SystemContext.run(REASON, () -> tx.execute(status -> {
            Instant latest = null;
            for (Key key : keys) {
                Instant until = repository.findByScopeAndKeyHash(key.scope(), key.keyHash())
                        .map(AuthAttempt::getBlockedUntil).orElse(null);
                if (until != null && until.isAfter(now) && (latest == null || until.isAfter(latest))) {
                    latest = until;
                }
            }
            return latest;
        }));
        if (blockedUntil != null) {
            long seconds = Math.max(1, Duration.between(now, blockedUntil).toSeconds());
            throw new TooManyRequestsException(BLOCKED_MESSAGE, seconds);
        }
    }

    private <T> T inTx(java.util.function.Supplier<T> action) {
        return SystemContext.run(REASON, () -> tx.execute(status -> action.get()));
    }

    /** Dentro da transacao do SystemContext: incrementa e, ao atingir o limite, grava o fim do bloqueio. */
    private AuthAttempt registerFailure(AuthAttemptScope scope, String keyHash, Duration window, int max) {
        Instant now = Instant.now(clock);
        repository.registerFailure(UuidCreator.getTimeOrderedEpoch(), scope.name(), keyHash, now, now.minus(window));
        AuthAttempt attempt = repository.findByScopeAndKeyHash(scope, keyHash).orElse(null);
        if (attempt != null && attempt.getFailures() >= max && attempt.getBlockedUntil() == null) {
            attempt.setBlockedUntil(attempt.getWindowStartedAt().plus(window));
            repository.save(attempt);
        }
        return attempt;
    }

    private static String normalize(String email) {
        String normalized = IdentityNormalizer.normalizeEmail(email);
        return normalized == null ? "" : normalized;
    }

    static String hash(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest((value == null ? "" : value).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 indisponivel", e);
        }
    }
}
