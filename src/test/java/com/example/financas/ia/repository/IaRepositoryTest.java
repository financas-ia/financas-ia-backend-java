package com.example.financas.ia.repository;

import com.example.financas.ia.domain.Ia;
import com.example.financas.ia.domain.IaSource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import com.example.financas.user.domain.entity.User;
import com.example.financas.user.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.test.context.ActiveProfiles;

import java.time.Instant;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;

@DataJpaTest
@ActiveProfiles("test")
class IaRepositoryTest {

    @Autowired
    private IaRepository iaRepository;

    @Autowired
    private UserRepository userRepository;

    private User saveUser() {
        User user = new User();
        user.setCpf("12345678901");
        user.setEmail("ia@test.com");
        user.setName("Ia User");
        user.setPassword("secret");
        user.setDateOfBirth(LocalDate.of(1990, 1, 1));
        user.setPhoneNumber("11999999999");
        return userRepository.saveAndFlush(user);
    }

    private Ia saveIa(User user) {
        return saveIa(user, "12/2026", IaSource.SCHEDULED);
    }

    private Ia saveIa(User user, String monthYear, IaSource source) {
        Ia ia = new Ia();
        ia.setInsight("Gaste menos");
        ia.setUser(user);
        ia.setMonthYear(monthYear);
        ia.setSource(source);
        return iaRepository.saveAndFlush(ia);
    }

    @Test
    void save_iaWithUser_isFoundById() {
        User user = saveUser();
        Ia saved = saveIa(user);

        Ia found = iaRepository.findById(saved.getId()).orElseThrow();

        assertEquals(user.getId(), found.getUser().getId());
        assertEquals("Gaste menos", found.getInsight());
    }

    @Test
    void save_iaPopulatesCreatedAtAndUpdatedAt() {
        Ia saved = saveIa(saveUser());

        Instant createdAt = saved.getCreatedAt();
        Instant updatedAt = saved.getUpdatedAt();
        assertNotNull(createdAt);
        assertNotNull(updatedAt);
    }

    @Test
    void findByUserIdAndMonthYear_existente_retornaInsight() {
        User user = saveUser();
        Ia saved = saveIa(user);

        assertEquals(saved.getId(), iaRepository.findByUserIdAndMonthYear(user.getId(), "12/2026").orElseThrow().getId());
        assertTrue(iaRepository.findByUserIdAndMonthYear(user.getId(), "11/2026").isEmpty());
    }

    @Test
    void existsByUserIdAndMonthYear_comEsemInsight_retornaBoolean() {
        User user = saveUser();
        saveIa(user);

        assertTrue(iaRepository.existsByUserIdAndMonthYear(user.getId(), "12/2026"));
        assertFalse(iaRepository.existsByUserIdAndMonthYear(user.getId(), "01/2027"));
    }

    @Test
    void findByUserId_paginado_retornaSomenteDoUsuario() {
        User user = saveUser();
        saveIa(user, "11/2026", IaSource.SCHEDULED);
        saveIa(user, "12/2026", IaSource.ON_DEMAND);

        assertEquals(2, iaRepository.findByUserId(user.getId(), PageRequest.of(0, 1)).getTotalElements());
        assertEquals(1, iaRepository.findByUserId(user.getId(), PageRequest.of(0, 1)).getContent().size());
        assertEquals(0, iaRepository.findByUserId(java.util.UUID.randomUUID(), PageRequest.of(0, 10)).getTotalElements());
    }

    @Test
    void countByUserIdAndMonthYearAndSource_filtraPorOrigem() {
        User user = saveUser();
        saveIa(user, "12/2026", IaSource.ON_DEMAND);

        assertEquals(1, iaRepository.countByUserIdAndMonthYearAndSource(user.getId(), "12/2026", IaSource.ON_DEMAND));
        assertEquals(0, iaRepository.countByUserIdAndMonthYearAndSource(user.getId(), "12/2026", IaSource.SCHEDULED));
    }

    @Test
    void save_insightLongo_ehPersistido() {
        User user = saveUser();
        Ia ia = new Ia();
        ia.setInsight("a".repeat(5000));
        ia.setUser(user);
        ia.setMonthYear("12/2026");
        iaRepository.saveAndFlush(ia);

        assertEquals(5000, iaRepository.findById(ia.getId()).orElseThrow().getInsight().length());
        assertEquals(IaSource.SCHEDULED, ia.getSource());
    }

    @Test
    void save_mesmoUsuarioEMes_violaUnicidade() {
        User user = saveUser();
        saveIa(user);

        assertThrows(DataIntegrityViolationException.class, () -> saveIa(user));
    }

    @Test
    void deleteByUserId_removeInsightsDoUsuario() {
        User user = saveUser();
        saveIa(user);

        assertEquals(1, iaRepository.deleteByUserId(user.getId()));
    }
}
