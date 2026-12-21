package com.example.financas.auth.service;


import com.example.financas.auth.domain.entity.PasswordRecovery;
import com.example.financas.auth.repository.PasswordRecoveryRepository;
import com.example.financas.shared.exception.NotFoundException;
import com.example.financas.shared.exception.ForbiddenException;
import com.example.financas.shared.mail.MailService;
import com.example.financas.user.domain.entity.User;
import jakarta.annotation.PreDestroy;
import org.apache.commons.codec.digest.DigestUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;


import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Service
public class PasswordRecoveryService {

    private static final Logger log = LoggerFactory.getLogger(PasswordRecoveryService.class);

    private final PasswordRecoveryRepository passwordRecoveryRepository;
    private final MailService mailService;
    private final Clock clock;
    private final Executor mailExecutor;
    private final ExecutorService ownedExecutor;

    @Autowired
    public PasswordRecoveryService(PasswordRecoveryRepository passwordRecoveryRepository, MailService mailService,
                                   Clock clock) {
        this(passwordRecoveryRepository, mailService, clock, Executors.newVirtualThreadPerTaskExecutor(), true);
    }

    /** Usado em testes para executar o envio de forma síncrona. */
    PasswordRecoveryService(PasswordRecoveryRepository passwordRecoveryRepository, MailService mailService,
                            Clock clock, Executor mailExecutor) {
        this(passwordRecoveryRepository, mailService, clock, mailExecutor, false);
    }

    private PasswordRecoveryService(PasswordRecoveryRepository passwordRecoveryRepository, MailService mailService,
                                    Clock clock, Executor mailExecutor, boolean owned) {
        this.passwordRecoveryRepository = passwordRecoveryRepository;
        this.mailService = mailService;
        this.clock = clock;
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

    public String generateRecoveryToken(User user) {

        String token = UUID.randomUUID().toString();

        String hash = DigestUtils.sha256Hex(token);

        PasswordRecovery passwordRecovery = new PasswordRecovery();
        passwordRecovery.setUser(user);
        passwordRecovery.setToken(hash);
        passwordRecovery.setExpirationDate(Instant.now(clock).plus(10, java.time.temporal.ChronoUnit.MINUTES));
        passwordRecovery.setValid(true);

        this.passwordRecoveryRepository.save(passwordRecovery);
        return token;
    }

    /**
     * Envio assíncrono: o tempo de resposta de /auth/request-password-recovery não depende do SMTP, o que
     * evita revelar se o e-mail existe. Falhas de envio são logadas (sem o token) e não chegam ao cliente.
     */
    public void sendRecoveryEmail(User user, String token) {
        String email = user.getEmail();
        this.mailExecutor.execute(() -> {
            try {
                this.mailService.sendResetPasswordEmail(email, token);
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

    public PasswordRecovery validateAndGetToken(String token) {
        String hashToken = DigestUtils.sha256Hex(token);
        PasswordRecovery passwordRecovery = this.passwordRecoveryRepository.findByTokenAndValidTrue(hashToken)
                .orElseThrow(() -> new NotFoundException("Invalid or expired password recovery token"));

        if (passwordRecovery.getExpirationDate().isBefore(Instant.now(clock))) {
            passwordRecovery.setValid(false);
            passwordRecoveryRepository.save(passwordRecovery);
            throw new ForbiddenException("Token has expired");
        }

        return passwordRecovery;
    }

    public void completeRecovery(PasswordRecovery passwordRecovery) {
        passwordRecovery.setValid(false);
        passwordRecovery.setUsedAt(Instant.now(clock));
        passwordRecoveryRepository.save(passwordRecovery);
    }
}
