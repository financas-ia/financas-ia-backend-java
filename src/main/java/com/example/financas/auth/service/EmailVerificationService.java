package com.example.financas.auth.service;

import com.example.financas.auth.domain.entity.EmailVerificationToken;
import com.example.financas.auth.repository.EmailVerificationTokenRepository;
import com.example.financas.config.db.SystemContext;
import com.example.financas.shared.exception.ForbiddenException;
import com.example.financas.shared.exception.dto.BadRequestException;
import com.example.financas.shared.mail.MailService;
import com.example.financas.shared.normalization.IdentityNormalizer;
import com.example.financas.user.domain.entity.User;
import com.example.financas.user.repository.UserRepository;
import jakarta.annotation.PreDestroy;
import org.apache.commons.codec.digest.DigestUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Verificacao de e-mail (#158). Desligada por padrao ({@code account.email-verification.enabled}): desligada, o
 * cadastro ja nasce verificado, para que ligar depois nao tranque essas contas. Ligada, o login exige o e-mail
 * confirmado pelo link enviado no cadastro.
 */
@Service
public class EmailVerificationService {

    public static final String NOT_VERIFIED_MESSAGE = "Email not verified";
    static final String INVALID_TOKEN_MESSAGE = "Invalid or expired email verification token";
    static final Duration TOKEN_TTL = Duration.ofHours(24);

    private static final Logger log = LoggerFactory.getLogger(EmailVerificationService.class);

    private final EmailVerificationTokenRepository tokenRepository;
    private final UserRepository userRepository;
    private final MailService mailService;
    private final Clock clock;
    private final boolean enabled;
    private final TransactionTemplate transactionTemplate;
    private final Executor mailExecutor;
    private final ExecutorService ownedExecutor;

    @Autowired
    public EmailVerificationService(EmailVerificationTokenRepository tokenRepository, UserRepository userRepository,
                                    MailService mailService, Clock clock,
                                    @Value("${account.email-verification.enabled:false}") boolean enabled,
                                    PlatformTransactionManager transactionManager) {
        this(tokenRepository, userRepository, mailService, clock, enabled, transactionManager,
                Executors.newVirtualThreadPerTaskExecutor(), true);
    }

    /** Usado em testes para executar o envio de forma sincrona. */
    EmailVerificationService(EmailVerificationTokenRepository tokenRepository, UserRepository userRepository,
                             MailService mailService, Clock clock, boolean enabled,
                             PlatformTransactionManager transactionManager, Executor mailExecutor) {
        this(tokenRepository, userRepository, mailService, clock, enabled, transactionManager, mailExecutor, false);
    }

    private EmailVerificationService(EmailVerificationTokenRepository tokenRepository, UserRepository userRepository,
                                     MailService mailService, Clock clock, boolean enabled,
                                     PlatformTransactionManager transactionManager, Executor mailExecutor,
                                     boolean owned) {
        this.tokenRepository = tokenRepository;
        this.userRepository = userRepository;
        this.mailService = mailService;
        this.clock = clock;
        this.enabled = enabled;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.mailExecutor = mailExecutor;
        this.ownedExecutor = owned ? (ExecutorService) mailExecutor : null;
    }

    @PreDestroy
    void shutdown() {
        if (ownedExecutor != null) {
            ownedExecutor.shutdown();
            try {
                if (!ownedExecutor.awaitTermination(10, TimeUnit.SECONDS)) {
                    log.warn("Envios de e-mail de verificacao ainda em andamento no desligamento");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /** Conta nova, antes do insert: com a verificacao desligada ela ja nasce verificada. */
    public void prepareNewUser(User user) {
        if (!enabled) {
            user.setEmailVerifiedAt(Instant.now(clock));
        }
    }

    /**
     * Gera o token da conta ainda nao verificada; {@code null} com a verificacao desligada. Roda dentro da
     * transacao de quem chama. O e-mail so deve sair depois do commit ({@link #sendVerificationEmail}).
     */
    public String issueToken(User user) {
        if (!enabled || user.getEmailVerifiedAt() != null) {
            return null;
        }
        String token = UUID.randomUUID().toString();
        Instant now = Instant.now(clock);
        EmailVerificationToken entity = new EmailVerificationToken();
        entity.setUserId(user.getId());
        entity.setTokenHash(DigestUtils.sha256Hex(token));
        entity.setCreatedAt(now);
        entity.setExpiresAt(now.plus(TOKEN_TTL));
        tokenRepository.save(entity);
        return token;
    }

    /** Assincrono: o tempo de resposta nao depende do SMTP (nem revela se a conta existe). Sem token, nao faz nada. */
    public void sendVerificationEmail(String email, String token) {
        if (token == null) {
            return;
        }
        mailExecutor.execute(() -> {
            try {
                mailService.sendEmailVerificationEmail(email, token);
            } catch (RuntimeException e) {
                log.error("Falha ao enviar e-mail de verificacao ({})", e.getClass().getSimpleName());
            }
        });
    }

    /** Login: chamar somente depois da senha conferida, para nao revelar se a conta existe. */
    public void requireVerified(User user) {
        if (enabled && user.getEmailVerifiedAt() == null) {
            throw new ForbiddenException(NOT_VERIFIED_MESSAGE);
        }
    }

    /** Rota publica: confirma o e-mail e consome o token. */
    public void verify(String token) {
        SystemContext.run("auth:verify-email", () -> transactionTemplate.execute(status -> {
            EmailVerificationToken entity = tokenRepository.findByTokenHash(DigestUtils.sha256Hex(token))
                    .filter(t -> t.getExpiresAt().isAfter(Instant.now(clock)))
                    .orElseThrow(() -> new BadRequestException(INVALID_TOKEN_MESSAGE));
            User user = userRepository.findById(entity.getUserId())
                    .filter(u -> !u.isBlocked() && u.getAnonymizedAt() == null)
                    .orElseThrow(() -> new BadRequestException(INVALID_TOKEN_MESSAGE));
            if (user.getEmailVerifiedAt() == null) {
                user.setEmailVerifiedAt(Instant.now(clock));
                userRepository.save(user);
            }
            tokenRepository.deleteAllByUserId(user.getId());
            return null;
        }));
    }

    /**
     * Rota publica: novo link para conta ainda nao verificada. Conta inexistente, bloqueada ou ja verificada nao
     * gera nada, e quem chama responde sempre igual.
     */
    public void resend(String rawEmail) {
        if (!enabled) {
            return;
        }
        String email = IdentityNormalizer.normalizeEmail(rawEmail);
        String token = SystemContext.run("auth:resend-verification", () -> transactionTemplate.execute(status ->
                userRepository.findByEmail(email)
                        .filter(u -> !u.isBlocked() && u.getEmailVerifiedAt() == null)
                        .map(u -> {
                            tokenRepository.deleteAllByUserId(u.getId());
                            return issueToken(u);
                        })
                        .orElse(null)));
        sendVerificationEmail(email, token);
    }
}
