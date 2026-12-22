package com.example.financas.user.service;

import com.example.financas.shared.lifecycle.UserDataEraser;
import com.example.financas.user.domain.entity.User;
import com.example.financas.user.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Pageable;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Purga de contas com a carencia vencida (#67): roda os {@link UserDataEraser} e anonimiza a PII (nome, e-mail, CPF,
 * telefone, nascimento, foto) numa transacao por usuario. Idempotente: so seleciona {@code anonymized_at IS NULL}.
 * {@link #anonymizeDue()} deve ser chamado dentro de um {@code SystemContext} e fora de transacao
 * (as transacoes abrem aqui dentro); o job diario faz isso.
 */
@Service
public class AccountAnonymizationService {

    private static final Logger log = LoggerFactory.getLogger(AccountAnonymizationService.class);

    static final String ANONYMIZED_NAME = "Usuario anonimizado";
    static final String ANONYMIZED_PHONE = "";
    static final LocalDate ANONYMIZED_BIRTH = LocalDate.of(1900, 1, 1);

    private final UserRepository userRepository;
    private final ObjectProvider<UserDataEraser> erasers;
    private final PasswordEncoder passwordEncoder;
    private final SavePhotoService savePhotoService;
    private final Clock clock;
    private final TransactionTemplate tx;
    private final int batchSize;

    public AccountAnonymizationService(UserRepository userRepository, ObjectProvider<UserDataEraser> erasers,
                                       PasswordEncoder passwordEncoder, SavePhotoService savePhotoService, Clock clock,
                                       PlatformTransactionManager transactionManager,
                                       @Value("${account.deletion.batch-size:100}") int batchSize) {
        this.userRepository = userRepository;
        this.erasers = erasers;
        this.passwordEncoder = passwordEncoder;
        this.savePhotoService = savePhotoService;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
        this.batchSize = Math.max(1, batchSize);
    }

    /** Devolve quantas contas foram anonimizadas. Erro em uma conta e logado (so o id) e as demais seguem. */
    public int anonymizeDue() {
        Instant now = Instant.now(this.clock);
        int done = 0;
        UUID lastId = null;
        while (true) {
            UUID cursor = lastId;
            List<UUID> ids = this.tx.execute(status ->
                    this.userRepository.findPurgeableIds(now, cursor, Pageable.ofSize(this.batchSize)));
            if (ids == null || ids.isEmpty()) {
                break;
            }
            for (UUID id : ids) {
                lastId = id;
                try {
                    if (Boolean.TRUE.equals(this.tx.execute(status -> anonymize(id, now)))) {
                        done++;
                        removePhotosBestEffort(id);
                    }
                } catch (RuntimeException e) {
                    // Sem a mensagem da excecao: ela pode carregar valores de coluna (PII).
                    log.error("Falha ao anonimizar o usuario {} ({}); tenta de novo no proximo ciclo", id, e.getClass().getSimpleName());
                }
            }
            if (ids.size() < this.batchSize) {
                break;
            }
        }
        return done;
    }

    /** Depois do commit (MinIO fora da transacao do banco): falha so e logada, sem PII; a remocao do pedido ja tentou antes. */
    private void removePhotosBestEffort(UUID id) {
        try {
            this.savePhotoService.deletePhotos(id);
        } catch (RuntimeException e) {
            log.warn("Nao foi possivel remover as fotos do usuario {} no MinIO ({})", id, e.getClass().getSimpleName());
        }
    }

    private boolean anonymize(UUID id, Instant now) {
        User user = this.userRepository.findById(id).orElse(null);
        if (user == null || user.getDeletedAt() == null || user.getAnonymizedAt() != null
                || user.getPurgeAfter() == null || user.getPurgeAfter().isAfter(now)) {
            return false;
        }
        this.erasers.orderedStream().forEach(eraser -> eraser.erase(id));

        // E-mail unico por id e no formato canonico (CHECK ck_users_email_canonical); senha aleatoria que ninguem conhece.
        user.setEmail("anonymized-" + id + "@anonymized.invalid");
        user.setCpf(null);
        user.setName(ANONYMIZED_NAME);
        user.setPhoneNumber(ANONYMIZED_PHONE);
        user.setDateOfBirth(ANONYMIZED_BIRTH);
        user.setPhotoUrl(null);
        user.setTwoFactorEnabled(false);
        user.setLastLoginAt(null);
        user.setPassword(this.passwordEncoder.encode(UUID.randomUUID().toString()));
        user.setAnonymizedAt(now);
        this.userRepository.save(user);
        return true;
    }
}
