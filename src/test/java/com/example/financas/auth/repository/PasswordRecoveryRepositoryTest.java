package com.example.financas.auth.repository;

import com.example.financas.auth.domain.entity.PasswordRecovery;
import com.example.financas.user.domain.entity.User;
import com.example.financas.user.repository.UserRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.test.context.ActiveProfiles;

import java.time.Instant;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

@DataJpaTest
@ActiveProfiles("test")
class PasswordRecoveryRepositoryTest {

    private static final Instant NOW = Instant.parse("2026-01-01T12:00:00Z");

    @Autowired
    private PasswordRecoveryRepository repository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private EntityManager entityManager;

    private PasswordRecovery recovery;

    @BeforeEach
    void setUp() {
        User user = new User();
        user.setCpf("11111111111");
        user.setEmail("a@test.com");
        user.setName("Ana");
        user.setPassword("secret");
        user.setDateOfBirth(LocalDate.of(1990, 1, 1));
        user.setPhoneNumber("11999999999");
        userRepository.save(user);

        PasswordRecovery pr = new PasswordRecovery();
        pr.setUser(user);
        pr.setToken("hash");
        pr.setExpirationDate(NOW.plusSeconds(600));
        recovery = repository.saveAndFlush(pr);
    }

    private PasswordRecovery reload() {
        entityManager.clear();
        return repository.findById(recovery.getId()).orElseThrow();
    }

    @Test
    void registerAttempt_stopsAtTheLimit() {
        for (int i = 0; i < 5; i++) {
            assertEquals(1, repository.registerAttempt(recovery.getId(), 5, NOW));
        }

        assertEquals(0, repository.registerAttempt(recovery.getId(), 5, NOW));
        assertEquals(5, reload().getAttempts());
    }

    @Test
    void consume_worksOnceAndBlocksNewAttempts() {
        assertEquals(1, repository.consume(recovery.getId(), NOW));
        assertEquals(0, repository.consume(recovery.getId(), NOW));
        assertEquals(0, repository.registerAttempt(recovery.getId(), 5, NOW));

        PasswordRecovery saved = reload();
        assertFalse(saved.isValid());
        assertNotNull(saved.getUsedAt());
    }
}
