package com.example.financas.auth.service;


import com.example.financas.auth.domain.entity.PasswordRecovery;
import com.example.financas.auth.repository.PasswordRecoveryRepository;
import com.example.financas.shared.mail.MailService;
import com.example.financas.user.domain.entity.User;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;


import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Service
public class PasswordRecoveryService {

    private static final Logger log = LoggerFactory.getLogger(PasswordRecoveryService.class);

    static final int MAX_ATTEMPTS = 5;
    private static final Duration CODE_TTL = Duration.ofMinutes(10);

    private final SecureRandom random = new SecureRandom();
    private final PasswordRecoveryRepository passwordRecoveryRepository;
    private final BCryptPasswordEncoder passwordEncoder;
    private final String dummyHash;
    private final MailService mailService;
    private final Clock clock;
    private final Executor mailExecutor;
    private final ExecutorService ownedExecutor;

    @Autowired
    public PasswordRecoveryService(PasswordRecoveryRepository passwordRecoveryRepository, MailService mailService,
                                   Clock clock, BCryptPasswordEncoder passwordEncoder) {
        this(passwordRecoveryRepository, mailService, clock, passwordEncoder, Executors.newVirtualThreadPerTaskExecutor(), true);
    }

    /** Usado em testes para executar o envio de forma síncrona. */
    PasswordRecoveryService(PasswordRecoveryRepository passwordRecoveryRepository, MailService mailService,
                            Clock clock, BCryptPasswordEncoder passwordEncoder, Executor mailExecutor) {
        this(passwordRecoveryRepository, mailService, clock, passwordEncoder, mailExecutor, false);
    }

    private PasswordRecoveryService(PasswordRecoveryRepository passwordRecoveryRepository, MailService mailService,
                                    Clock clock, BCryptPasswordEncoder passwordEncoder, Executor mailExecutor,
                                    boolean owned) {
        this.passwordRecoveryRepository = passwordRecoveryRepository;
        this.mailService = mailService;
        this.clock = clock;
        this.passwordEncoder = passwordEncoder;
        this.dummyHash = passwordEncoder.encode(randomCode());
        this.mailExecutor = mailExecutor;
        this.ownedExecutor = owned ? (ExecutorService) mailExecutor : null;
    }

    @PreDestroy
    void shutdown() {
        if (ownedExecutor != null) {
            ownedExecutor.shutdown();
            try {
                if (!ownedExecutor.awaitTermination(10, java.util.concurrent.TimeUnit.SECONDS)) {
                    log.warn("Envios de e-mail de recuperacao ainda em andamento no desligamento");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /** Codigo em claro (vai so no e-mail) e o hash BCrypt (vai para o banco). */
    public record RecoveryCode(String code, String hash) {
    }

    /**
     * Gera o codigo de 6 digitos. Chamar fora de transacao (BCrypt) e exista a conta ou nao, para o tempo de
     * resposta nao revelar se ela existe.
     */
    public RecoveryCode newRecoveryCode() {
        String code = randomCode();
        return new RecoveryCode(code, passwordEncoder.encode(code));
    }

    public void saveRecoveryCode(User user, String codeHash) {
        PasswordRecovery passwordRecovery = new PasswordRecovery();
        passwordRecovery.setUser(user);
        passwordRecovery.setToken(codeHash);
        passwordRecovery.setExpirationDate(Instant.now(clock).plus(CODE_TTL));
        passwordRecovery.setValid(true);

        this.passwordRecoveryRepository.save(passwordRecovery);
    }

    private String randomCode() {
        return String.format("%06d", random.nextInt(1_000_000));
    }

    /**
     * Envio assíncrono: o tempo de resposta de /auth/request-password-recovery não depende do SMTP, o que
     * evita revelar se o e-mail existe. Falhas de envio são logadas (sem o código) e não chegam ao cliente.
     */
    public void sendRecoveryEmail(User user, String code) {
        String email = user.getEmail();
        this.mailExecutor.execute(() -> {
            try {
                this.mailService.sendResetPasswordEmail(email, code);
            } catch (RuntimeException e) {
                log.error("Falha ao enviar e-mail de recuperacao de senha ({})", e.getClass().getSimpleName());
            }
        });
    }

    public void invalidAllTokens(User user) {
        List<PasswordRecovery> listPasswordRecovery = this.passwordRecoveryRepository.findByUserAndValidTrue(user);
        listPasswordRecovery.forEach(c -> c.setValid(false));
        this.passwordRecoveryRepository.saveAll(listPasswordRecovery);
    }

    /**
     * Consome uma tentativa do codigo ativo mais recente, ANTES da comparacao. O UPDATE e condicional (atomico), entao
     * pedidos em paralelo nao passam de {@link #MAX_ATTEMPTS}. Vazio: sem codigo, vencido ou esgotado. Quem chama
     * precisa commitar a transacao mesmo que o codigo esteja errado.
     */
    public Optional<PasswordRecovery> registerAttempt(User user) {
        Instant now = Instant.now(clock);
        return this.passwordRecoveryRepository.findFirstByUserAndValidTrueOrderByCreatedAtDesc(user)
                .filter(recovery -> recovery.getExpirationDate().isAfter(now))
                .filter(recovery -> this.passwordRecoveryRepository.registerAttempt(recovery.getId(), MAX_ATTEMPTS, now) == 1);
    }

    /** Sem {@code recovery} faz uma comparacao de descarte, para o tempo de resposta ser o mesmo. */
    public boolean matches(String code, PasswordRecovery recovery) {
        if (recovery == null) {
            passwordEncoder.matches(code, dummyHash);
            return false;
        }
        return passwordEncoder.matches(code, recovery.getToken());
    }

    /** Uso unico: false se o codigo ja foi consumido ou invalidado por outra requisicao. */
    public boolean completeRecovery(UUID recoveryId) {
        return this.passwordRecoveryRepository.consume(recoveryId, Instant.now(clock)) == 1;
    }
}
